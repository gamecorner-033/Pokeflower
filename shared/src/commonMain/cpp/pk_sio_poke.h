// PokeFlower — Latency-tolerant Gen 3 Pokemon Link Cable driver (MPK1) over mGBA's GBASIODriver.
//
// Adapts libretro/gpsp's SERIAL_MODE_SERIAL_POKE state machine (Copyright 2025 David Guillen Fandos,
// GPLv2+) to mGBA 0.10.5's SIO_MULTI driver + mTimingEvent scheduler so 2-4 devices can play
// Pokemon Quetzal ("M Player" co-op) and any standard Gen 3 Pokemon game/hack over Wi-Fi or WAN
// with zero ROM patching. GPL-3.0 (see NOTICE).
#ifndef PK_SIO_POKE_H
#define PK_SIO_POKE_H

#include <stdbool.h>
#include <stdint.h>

struct mCore;

#define PK_SIO_POKE_PACKET_SIZE 24

// Link protocol states reported in pk_sio_poke_status() bits 0..1
enum {
    PK_SIO_POKE_STATE_OFF       = 0,
    PK_SIO_POKE_STATE_PREINIT   = 1,
    PK_SIO_POKE_STATE_HANDSHAKE = 2,
    PK_SIO_POKE_STATE_CONNECTED = 3,
};

/** Attach the MPK1 Gen 3 Link Cable driver to a running GBA mCore (clientId 0=Master, 1..3=Slave).
 *  Call on the emulation thread (between frames, under pk_coreLock write lock). */
bool pk_sio_poke_attach(struct mCore* core, int clientId);

/** Detach the MPK1 driver from [core] (or forget state if core == NULL) and restore default SIO.
 *  Call on the emulation thread under pk_coreLock write lock. */
void pk_sio_poke_detach(struct mCore* core);

/** True while attached to the active GBA core. */
bool pk_sio_poke_active(void);

/** Run once per GBA frame after core->runFrame(): keepalives, peer timeouts, slave pacing. */
void pk_sio_poke_frame_tick(struct mCore* core);

/** Thread-safe: push an incoming 24-byte MPK1 packet from remote peer [fromClientId] (0..3). */
bool pk_sio_poke_push_rx(int fromClientId, const uint8_t* pkt, int len);

/** Thread-safe: pop the next outgoing 24-byte MPK1 packet to broadcast. Returns 24, or 0 if empty. */
int pk_sio_poke_pop_tx(uint8_t* outPkt, int cap);

/** Thread-safe: packed status word:
 *  bits 0..1 = PK_SIO_POKE_STATE_* (local state; 0 if detached)
 *  bits 4..7 = active peer bitmask (bit i set if peer i has been heard from recently)
 *  bits 8..9 = local clientId (0..3) */
int pk_sio_poke_status(void);

#endif
