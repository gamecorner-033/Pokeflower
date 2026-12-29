// PokeFlower — Latency-tolerant Gen 3 Pokemon Link Cable driver (MPK1) over mGBA's GBASIODriver.
//
// Protocol state machine adapted from libretro/gpsp serial_proto.c (SERIAL_MODE_SERIAL_POKE,
// Copyright (C) 2025 David Guillen Fandos <david@davidgf.net>, GPLv2+), wired directly into
// mGBA 0.10.5's struct GBASIODriver (SIO_MULTI) and mTiming scheduler.
// GPL-3.0 (see NOTICE).

#include "pk_sio_poke.h"

#include <pthread.h>
#include <string.h>

#include <mgba/core/core.h>
#include <mgba/core/timing.h>
#include <mgba/internal/gba/gba.h>
#include <mgba/internal/gba/io.h>
#include <mgba/internal/gba/sio.h>

#define MAX_QPACK             128
#define MAX_QPACK_MASK        (MAX_QPACK - 1)
#define MAX_TX_QUEUE          128
#define MAX_TX_QUEUE_MASK     (MAX_TX_QUEUE - 1)

#define NET_SERPOKE_HEADER    0x4D504B31u /* "MPK1" */

#define STATE_PREINIT         0u
#define STATE_HANDSHAKE       1u
#define STATE_CONNECTED       2u

#define SEQ_HANDSHAKE_TOKENS  18u
#define SLAVE_IRQ_CYCLES_C    28672   /* ~1.7ms, ~9.5 IRQs/frame during data exchange */
#define SLAVE_IRQ_CYCLES_H    280064  /* ~16.7ms, ~1 IRQ/frame during handshake */
#define MAX_FRAME_TIMEOUT     240u    /* ~4s before silent peer is dropped */
#define KEEPALIVE_FRAMES      60u     /* Send state keepalive every ~1s */

#define MAX_UNREAD_PACKETS    8u
#define MAX_LATE_PACKETS      (MAX_QPACK / 2)

#define MASTER_HANDSHAKE      0x8FFFu
#define SLAVE_HANDSHAKE       0xB9A0u

/* GBA SIO_MULTI baud cycle timings for 16-bit transfer (9600 / 38400 / 57600 / 115200 bps) */
static const int32_t kMultiBaudCycles[4] = { 31457, 7864, 5242, 2621 };

struct PkSioPokePeer {
    uint16_t data[MAX_QPACK][8];
    uint16_t state;
    uint8_t  count;
    uint8_t  head;
    uint8_t  recvd;
    uint8_t  timeout;
    uint8_t  seen;
};

struct PkSioPokeDriver {
    struct GBASIODriver d;
    struct mTimingEvent irqEvent;
    struct mTimingEvent slaveEvent;
    struct GBA* gba;
    int clientId;          /* 0 = Master, 1..3 = Slave, -1 = detached */
    bool attached;
    bool loaded;

    pthread_mutex_t lock;

    /* MPK1 protocol state (protected by lock) */
    struct PkSioPokePeer peer[4];
    uint16_t checksum;
    uint16_t nonzero;
    uint8_t  offset;
    uint8_t  hscnt;
    uint8_t  kacnt;
    uint8_t  unread;

    /* Outgoing 24-byte MPK1 packet ring (protected by lock) */
    uint8_t  txBuf[MAX_TX_QUEUE][PK_SIO_POKE_PACKET_SIZE];
    uint32_t txHead;
    uint32_t txTail;
    uint32_t txCount;
};

static struct PkSioPokeDriver sDrv;
static bool sMutexReady = false;

static void ensureMutex(void) {
    if (!sMutexReady) {
        pthread_mutex_init(&sDrv.lock, NULL);
        sMutexReady = true;
    }
}

static inline void putBe32(uint8_t* dst, uint32_t v) {
    dst[0] = (uint8_t) (v >> 24);
    dst[1] = (uint8_t) (v >> 16);
    dst[2] = (uint8_t) (v >> 8);
    dst[3] = (uint8_t) v;
}

static inline uint32_t getBe32(const uint8_t* src) {
    return ((uint32_t) src[0] << 24) |
           ((uint32_t) src[1] << 16) |
           ((uint32_t) src[2] << 8)  |
           (uint32_t) src[3];
}

static bool isAllZero16(const uint16_t* words, size_t n) {
    for (size_t i = 0; i < n; i++) {
        if (words[i] != 0u) return false;
    }
    return true;
}

/* Caller holds sDrv.lock */
static void resetProtoLocked(void) {
    memset(sDrv.peer, 0, sizeof(sDrv.peer));
    sDrv.checksum = 0;
    sDrv.nonzero = 0;
    sDrv.offset = 0;
    sDrv.hscnt = 0;
    sDrv.kacnt = 0;
    sDrv.unread = 0;
}

/* Caller holds sDrv.lock */
static void enqueueTxLocked(uint16_t state, const uint16_t* words8) {
    uint8_t pkt[PK_SIO_POKE_PACKET_SIZE];
    uint32_t flags = (uint32_t) state | (words8 ? 0x80000000u : 0u);
    putBe32(pkt + 0, NET_SERPOKE_HEADER);
    putBe32(pkt + 4, flags);
    if (words8) {
        for (int i = 0; i < 8; i++) {
            pkt[8 + i * 2]     = (uint8_t) (words8[i] >> 8);
            pkt[8 + i * 2 + 1] = (uint8_t) (words8[i] & 0xFFu);
        }
    } else {
        memset(pkt + 8, 0, 16);
    }
    if (sDrv.txCount >= MAX_TX_QUEUE) {
        /* Drop oldest packet to keep queue fresh under transient stalls */
        sDrv.txHead = (sDrv.txHead + 1u) & MAX_TX_QUEUE_MASK;
        sDrv.txCount--;
    }
    memcpy(sDrv.txBuf[sDrv.txTail], pkt, PK_SIO_POKE_PACKET_SIZE);
    sDrv.txTail = (sDrv.txTail + 1u) & MAX_TX_QUEUE_MASK;
    sDrv.txCount++;
}

static inline uint16_t multiStatusBits(int clientId) {
    /* Bit 3 = Ready (all GBAs ready), Bits 4..5 = Device ID, Bit 2 = Slave (non-zero id), Bit 6 = 0 (no error) */
    return (uint16_t) (0x0008u | (((uint16_t) (clientId & 3)) << 4) | (clientId ? 0x0004u : 0u));
}

static inline void writeMultiReg(struct GBA* gba, int idx, uint16_t val) {
    gba->memory.io[(REG_SIOMULTI0 >> 1) + idx] = val;
}

static inline uint16_t readSendReg(struct GBA* gba) {
    return gba->memory.io[REG_SIOMLT_SEND >> 1];
}

/* Master (clientId == 0) transfer logic, called when Busy=1 is written to SIOCNT */
static void masterSend(struct GBA* gba) {
    pthread_mutex_lock(&sDrv.lock);
    uint16_t mvalue = readSendReg(gba);
    writeMultiReg(gba, 0, mvalue);

    if (sDrv.peer[0].state == STATE_PREINIT) {
        if (mvalue == SLAVE_HANDSHAKE) {
            sDrv.peer[0].state = STATE_HANDSHAKE;
            for (int i = 1; i <= 3; i++) writeMultiReg(gba, i, 0);
            enqueueTxLocked(sDrv.peer[0].state, NULL);
        } else {
            for (int i = 1; i <= 3; i++) writeMultiReg(gba, i, 0xFFFFu);
        }
    } else if (sDrv.peer[0].state == STATE_HANDSHAKE) {
        for (int i = 1; i <= 3; i++) {
            writeMultiReg(gba, i,
                sDrv.peer[i].state == STATE_HANDSHAKE ? SLAVE_HANDSHAKE : 0xFFFFu);
        }
        if (mvalue == MASTER_HANDSHAKE) {
            sDrv.peer[0].state = STATE_CONNECTED;
            sDrv.checksum = 0;
            sDrv.offset = 0;
            sDrv.hscnt = 0;
            for (int i = 1; i <= 3; i++) {
                sDrv.peer[i].count = 0;
                sDrv.peer[i].head = 0;
            }
        }
        enqueueTxLocked(sDrv.peer[0].state, NULL);
    } else {
        /* STATE_CONNECTED */
        if (mvalue != SLAVE_HANDSHAKE) {
            sDrv.hscnt = 0;
        } else if (++sDrv.hscnt > SEQ_HANDSHAKE_TOKENS) {
            sDrv.peer[0].state = STATE_HANDSHAKE;
            for (int i = 1; i <= 3; i++) writeMultiReg(gba, i, 0xFFFFu);
            enqueueTxLocked(STATE_HANDSHAKE, NULL);
            pthread_mutex_unlock(&sDrv.lock);
            return;
        }

        if (sDrv.offset == 0u) {
            for (int i = 1; i <= 3; i++) {
                writeMultiReg(gba, i, sDrv.checksum);
                sDrv.peer[i].recvd = (uint8_t) (sDrv.peer[i].count > 0u);
            }
            sDrv.offset = 1u;
            sDrv.checksum = 0;
        } else {
            uint8_t wordIdx = (uint8_t) (sDrv.offset - 1u);
            uint16_t* frame0 = sDrv.peer[0].data[sDrv.peer[0].head];
            frame0[wordIdx] = mvalue;
            sDrv.checksum = (uint16_t) (sDrv.checksum + mvalue);

            for (int i = 1; i <= 3; i++) {
                if (sDrv.peer[i].recvd) {
                    uint16_t w = sDrv.peer[i].data[sDrv.peer[i].head][wordIdx];
                    sDrv.checksum = (uint16_t) (sDrv.checksum + w);
                    writeMultiReg(gba, i, w);
                } else {
                    writeMultiReg(gba, i, 0);
                }
            }

            if (sDrv.offset++ >= 8u) {
                if (isAllZero16(frame0, 8)) {
                    enqueueTxLocked(STATE_CONNECTED, NULL);
                } else {
                    enqueueTxLocked(STATE_CONNECTED, frame0);
                }
                sDrv.offset = 0;
                for (int i = 1; i <= 3; i++) {
                    if (sDrv.peer[i].recvd && sDrv.peer[i].count > 0u) {
                        sDrv.peer[i].head = (uint8_t) ((sDrv.peer[i].head + 1u) & MAX_QPACK_MASK);
                        sDrv.peer[i].count--;
                    }
                }
            }
        }
    }
    pthread_mutex_unlock(&sDrv.lock);
}

/* Caller holds sDrv.lock */
static bool slaveAheadLocked(int cid) {
    if (sDrv.unread < MAX_UNREAD_PACKETS) return false;
    for (int i = 0; i <= 3; i++) {
        if (i != cid && sDrv.peer[i].count > MAX_LATE_PACKETS) return false;
    }
    return true;
}

/* Slave (clientId 1..3) synthetic master tick */
static bool slaveTick(struct GBA* gba) {
    pthread_mutex_lock(&sDrv.lock);
    int cid = sDrv.clientId;
    if (cid < 1 || cid > 3) {
        pthread_mutex_unlock(&sDrv.lock);
        return false;
    }

    uint16_t sendVal = readSendReg(gba);
    writeMultiReg(gba, cid, sendVal);

    if (sDrv.peer[0].state == STATE_PREINIT) {
        pthread_mutex_unlock(&sDrv.lock);
        return false;
    }

    if (sDrv.peer[0].state == STATE_HANDSHAKE) {
        sDrv.peer[cid].state = (sendVal == SLAVE_HANDSHAKE) ? STATE_HANDSHAKE : STATE_PREINIT;
        for (int i = 0; i <= 3; i++) {
            if (i != cid) {
                writeMultiReg(gba, i,
                    sDrv.peer[i].state == STATE_HANDSHAKE ? SLAVE_HANDSHAKE : 0xFFFFu);
            }
        }
        enqueueTxLocked(sDrv.peer[cid].state, NULL);
        pthread_mutex_unlock(&sDrv.lock);
        return true;
    }

    /* Master is in STATE_CONNECTED */
    if (sDrv.peer[cid].state == STATE_HANDSHAKE) {
        sDrv.peer[cid].state = STATE_CONNECTED;
        sDrv.checksum = 0;
        sDrv.offset = 0;
        sDrv.hscnt = 0;
        sDrv.unread = 0;

        writeMultiReg(gba, 0, MASTER_HANDSHAKE);
        for (int i = 1; i <= 3; i++) {
            if (i != cid) {
                writeMultiReg(gba, i,
                    sDrv.peer[i].state == STATE_HANDSHAKE ? SLAVE_HANDSHAKE : 0xFFFFu);
            }
        }
        enqueueTxLocked(sDrv.peer[cid].state, NULL);
        pthread_mutex_unlock(&sDrv.lock);
        return true;
    }

    if (sDrv.peer[cid].state == STATE_CONNECTED) {
        if (sDrv.offset == 0u && slaveAheadLocked(cid)) {
            pthread_mutex_unlock(&sDrv.lock);
            return false;
        }
        if (sendVal != SLAVE_HANDSHAKE) {
            sDrv.hscnt = 0;
        } else if (++sDrv.hscnt > SEQ_HANDSHAKE_TOKENS) {
            sDrv.peer[cid].state = STATE_HANDSHAKE;
            enqueueTxLocked(STATE_HANDSHAKE, NULL);
            pthread_mutex_unlock(&sDrv.lock);
            return false;
        }

        if (sDrv.offset == 0u) {
            for (int i = 0; i <= 3; i++) {
                if (i == cid) sDrv.peer[i].count = 1u;
                writeMultiReg(gba, i, sDrv.checksum);
                sDrv.peer[i].recvd = (uint8_t) (sDrv.peer[i].count > 0u);
            }
            sDrv.checksum = 0;
            sDrv.nonzero = 0;
            sDrv.offset = 1u;
        } else {
            uint8_t wordIdx = (uint8_t) (sDrv.offset - 1u);
            uint16_t* myFrame = sDrv.peer[cid].data[sDrv.peer[cid].head];
            myFrame[wordIdx] = sendVal;

            for (int i = 0; i <= 3; i++) {
                if (sDrv.peer[i].recvd) {
                    uint16_t w = sDrv.peer[i].data[sDrv.peer[i].head][wordIdx];
                    writeMultiReg(gba, i, w);
                    sDrv.checksum = (uint16_t) (sDrv.checksum + w);
                    sDrv.nonzero |= w;
                } else {
                    writeMultiReg(gba, i, 0);
                }
            }

            if (sDrv.offset++ >= 8u) {
                if (isAllZero16(myFrame, 8)) {
                    enqueueTxLocked(STATE_CONNECTED, NULL);
                } else {
                    enqueueTxLocked(STATE_CONNECTED, myFrame);
                }
                sDrv.offset = 0;
                if (sDrv.nonzero && sDrv.unread < MAX_UNREAD_PACKETS) {
                    sDrv.unread++;
                }
                for (int i = 0; i <= 3; i++) {
                    if (sDrv.peer[i].recvd && sDrv.peer[i].count > 0u) {
                        sDrv.peer[i].head = (uint8_t) ((sDrv.peer[i].head + 1u) & MAX_QPACK_MASK);
                        sDrv.peer[i].count--;
                    }
                }
            }
        }
        pthread_mutex_unlock(&sDrv.lock);
        return true;
    }

    pthread_mutex_unlock(&sDrv.lock);
    return false;
}

/* mTiming callback: master SIO transfer completed */
static void onMasterIrq(struct mTiming* timing, void* context, uint32_t cyclesLate) {
    (void) timing;
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) context;
    struct GBA* gba = drv->gba;
    if (!gba || !drv->loaded || gba->sio.mode != SIO_MULTI) return;

    uint16_t siocnt = (uint16_t) ((gba->sio.siocnt & ~0x0080u) & 0xFF83u) | multiStatusBits(drv->clientId);
    gba->sio.siocnt = siocnt;
    gba->memory.io[REG_SIOCNT >> 1] = siocnt;
    if (siocnt & 0x4000u) {
        GBARaiseIRQ(gba, GBA_IRQ_SIO, cyclesLate);
    }
}

/* mTiming callback: slave synthetic master transfer pulse */
static void onSlaveTick(struct mTiming* timing, void* context, uint32_t cyclesLate) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) context;
    struct GBA* gba = drv->gba;
    if (!gba || !drv->loaded || gba->sio.mode != SIO_MULTI || drv->clientId < 1) return;

    bool doIrq = slaveTick(gba);

    pthread_mutex_lock(&drv->lock);
    int32_t nextCycles = (drv->peer[0].state == STATE_CONNECTED) ? SLAVE_IRQ_CYCLES_C : SLAVE_IRQ_CYCLES_H;
    pthread_mutex_unlock(&drv->lock);

    int32_t delay = nextCycles - (int32_t) cyclesLate;
    if (delay < 256) delay = 256;
    mTimingSchedule(timing, &drv->slaveEvent, delay);

    if (doIrq) {
        uint16_t siocnt = (uint16_t) ((gba->sio.siocnt & ~0x0080u) & 0xFF83u) | multiStatusBits(drv->clientId);
        gba->sio.siocnt = siocnt;
        gba->memory.io[REG_SIOCNT >> 1] = siocnt;
        if (siocnt & 0x4000u) {
            GBARaiseIRQ(gba, GBA_IRQ_SIO, cyclesLate);
        }
    }
}

/* --- GBASIODriver vtable --- */

static bool drvInit(struct GBASIODriver* driver) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) driver;
    drv->gba = driver->p ? driver->p->p : NULL;
    drv->irqEvent.name = "PkSioPoke Master IRQ";
    drv->irqEvent.callback = onMasterIrq;
    drv->irqEvent.context = drv;
    drv->irqEvent.priority = 0x80;

    drv->slaveEvent.name = "PkSioPoke Slave Tick";
    drv->slaveEvent.callback = onSlaveTick;
    drv->slaveEvent.context = drv;
    drv->slaveEvent.priority = 0x81;
    return true;
}

static void drvDeinit(struct GBASIODriver* driver) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) driver;
    if (drv->gba) {
        mTimingDeschedule(&drv->gba->timing, &drv->irqEvent);
        mTimingDeschedule(&drv->gba->timing, &drv->slaveEvent);
    }
    drv->loaded = false;
    drv->gba = NULL;
}

static bool drvLoad(struct GBASIODriver* driver) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) driver;
    struct GBA* gba = driver->p ? driver->p->p : NULL;
    drv->gba = gba;
    if (!gba) return false;

    drv->loaded = true;
    pthread_mutex_lock(&drv->lock);
    resetProtoLocked();
    pthread_mutex_unlock(&drv->lock);

    uint16_t siocnt = (uint16_t) (gba->sio.siocnt & 0xFF83u) | multiStatusBits(drv->clientId);
    gba->sio.siocnt = siocnt;
    gba->memory.io[REG_SIOCNT >> 1] = siocnt;

    mTimingDeschedule(&gba->timing, &drv->irqEvent);
    mTimingDeschedule(&gba->timing, &drv->slaveEvent);
    if (drv->clientId >= 1) {
        mTimingSchedule(&gba->timing, &drv->slaveEvent, SLAVE_IRQ_CYCLES_H);
    }
    return true;
}

static bool drvUnload(struct GBASIODriver* driver) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) driver;
    if (drv->gba) {
        mTimingDeschedule(&drv->gba->timing, &drv->irqEvent);
        mTimingDeschedule(&drv->gba->timing, &drv->slaveEvent);
    }
    drv->loaded = false;
    return true;
}

static uint16_t drvWriteRegister(struct GBASIODriver* driver, uint32_t address, uint16_t value) {
    struct PkSioPokeDriver* drv = (struct PkSioPokeDriver*) driver;
    struct GBA* gba = drv->gba;
    if (!gba) return value;

    if (address == REG_RCNT) {
        uint16_t siocnt = (uint16_t) (gba->sio.siocnt & 0xFF83u) | multiStatusBits(drv->clientId);
        gba->sio.siocnt = siocnt;
        gba->memory.io[REG_SIOCNT >> 1] = siocnt;
        return value;
    }

    if (address == REG_SIOCNT) {
        uint16_t out = (uint16_t) (value & 0xFF83u) | multiStatusBits(drv->clientId);
        if (drv->clientId == 0) {
            if ((value & 0x0080u) && !mTimingIsScheduled(&gba->timing, &drv->irqEvent)) {
                masterSend(gba);
                int32_t cyc = kMultiBaudCycles[value & 3u];
                mTimingSchedule(&gba->timing, &drv->irqEvent, cyc);
                out |= 0x0080u;
            } else if (!mTimingIsScheduled(&gba->timing, &drv->irqEvent)) {
                out &= (uint16_t) ~0x0080u;
            }
        } else {
            /* Slave never drives Busy=1 directly; synthetic master clears it on IRQ */
            out &= (uint16_t) ~0x0080u;
        }
        gba->memory.io[REG_SIOCNT >> 1] = out;
        return out;
    }

    return value;
}

/* --- Public API --- */

bool pk_sio_poke_attach(struct mCore* core, int clientId) {
    ensureMutex();
    if (!core || core->platform(core) != mPLATFORM_GBA || clientId < 0 || clientId > 3) {
        return false;
    }
    struct GBA* gba = (struct GBA*) core->board;
    if (!gba) return false;

    if (sDrv.attached) {
        pk_sio_poke_detach(core);
    }

    pthread_mutex_lock(&sDrv.lock);
    resetProtoLocked();
    sDrv.txHead = 0;
    sDrv.txTail = 0;
    sDrv.txCount = 0;
    sDrv.clientId = clientId;
    sDrv.attached = true;
    sDrv.loaded = false;
    pthread_mutex_unlock(&sDrv.lock);

    sDrv.d.p = NULL;
    sDrv.d.init = drvInit;
    sDrv.d.deinit = drvDeinit;
    sDrv.d.load = drvLoad;
    sDrv.d.unload = drvUnload;
    sDrv.d.writeRegister = drvWriteRegister;

    GBASIOSetDriver(&gba->sio, &sDrv.d, SIO_MULTI);
    return true;
}

void pk_sio_poke_detach(struct mCore* core) {
    ensureMutex();
    if (core && core->platform(core) == mPLATFORM_GBA && sDrv.attached) {
        struct GBA* gba = (struct GBA*) core->board;
        if (gba && gba->sio.drivers.multiplayer == &sDrv.d) {
            GBASIOSetDriver(&gba->sio, NULL, SIO_MULTI);
        }
    }
    pthread_mutex_lock(&sDrv.lock);
    sDrv.attached = false;
    sDrv.loaded = false;
    sDrv.clientId = -1;
    sDrv.gba = NULL;
    resetProtoLocked();
    sDrv.txHead = 0;
    sDrv.txTail = 0;
    sDrv.txCount = 0;
    pthread_mutex_unlock(&sDrv.lock);
}

bool pk_sio_poke_active(void) {
    return sDrv.attached;
}

void pk_sio_poke_frame_tick(struct mCore* core) {
    (void) core;
    if (!sDrv.attached) return;

    pthread_mutex_lock(&sDrv.lock);
    int cid = sDrv.clientId;
    if (cid >= 0 && cid <= 3) {
        if (++sDrv.kacnt >= KEEPALIVE_FRAMES) {
            sDrv.kacnt = 0;
            enqueueTxLocked(sDrv.peer[cid].state, NULL);
        }
        if (sDrv.unread > 0u) {
            sDrv.unread--;
        }
        for (int i = 0; i <= 3; i++) {
            if (i != cid && sDrv.peer[i].seen) {
                if (++sDrv.peer[i].timeout >= MAX_FRAME_TIMEOUT) {
                    memset(&sDrv.peer[i], 0, sizeof(sDrv.peer[i]));
                }
            }
        }
    }
    pthread_mutex_unlock(&sDrv.lock);
}

bool pk_sio_poke_push_rx(int fromClientId, const uint8_t* pkt, int len) {
    if (!sDrv.attached || !pkt || len != PK_SIO_POKE_PACKET_SIZE) return false;
    if (fromClientId < 0 || fromClientId > 3) return false;
    if (getBe32(pkt) != NET_SERPOKE_HEADER) return false;

    uint32_t flags = getBe32(pkt + 4);
    pthread_mutex_lock(&sDrv.lock);
    if (!sDrv.attached || fromClientId == sDrv.clientId) {
        pthread_mutex_unlock(&sDrv.lock);
        return false;
    }

    struct PkSioPokePeer* p = &sDrv.peer[fromClientId];
    p->seen = 1u;
    p->timeout = 0u;
    p->state = (uint16_t) (flags & 0xFFFFu);

    if ((flags & 0x80000000u) && p->count < MAX_QPACK) {
        uint8_t slot = (uint8_t) ((p->head + p->count) & MAX_QPACK_MASK);
        for (int i = 0; i < 8; i++) {
            p->data[slot][i] = (uint16_t) (((uint16_t) pkt[8 + i * 2] << 8) | pkt[8 + i * 2 + 1]);
        }
        p->count++;
    }
    pthread_mutex_unlock(&sDrv.lock);
    return true;
}

int pk_sio_poke_pop_tx(uint8_t* outPkt, int cap) {
    if (!sDrv.attached || !outPkt || cap < PK_SIO_POKE_PACKET_SIZE) return 0;

    pthread_mutex_lock(&sDrv.lock);
    if (sDrv.txCount == 0u) {
        pthread_mutex_unlock(&sDrv.lock);
        return 0;
    }
    memcpy(outPkt, sDrv.txBuf[sDrv.txHead], PK_SIO_POKE_PACKET_SIZE);
    sDrv.txHead = (sDrv.txHead + 1u) & MAX_TX_QUEUE_MASK;
    sDrv.txCount--;
    pthread_mutex_unlock(&sDrv.lock);
    return PK_SIO_POKE_PACKET_SIZE;
}

int pk_sio_poke_status(void) {
    if (!sDrv.attached) return 0;

    pthread_mutex_lock(&sDrv.lock);
    if (!sDrv.attached || sDrv.clientId < 0 || sDrv.clientId > 3) {
        pthread_mutex_unlock(&sDrv.lock);
        return 0;
    }
    int cid = sDrv.clientId;
    int st = PK_SIO_POKE_STATE_PREINIT + (int) (sDrv.peer[cid].state & 3u);
    if (st > PK_SIO_POKE_STATE_CONNECTED) st = PK_SIO_POKE_STATE_CONNECTED;
    int mask = (1 << cid);
    for (int i = 0; i <= 3; i++) {
        if (i != cid && sDrv.peer[i].seen) mask |= (1 << i);
    }
    pthread_mutex_unlock(&sDrv.lock);
    return (st & 3) | ((mask & 0xF) << 4) | ((cid & 3) << 8);
}
