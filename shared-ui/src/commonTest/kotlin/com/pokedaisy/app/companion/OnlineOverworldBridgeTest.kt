package com.pokedaisy.app.companion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnlineOverworldBridgeTest {

    private fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun u32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or
            ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or
            ((b[off + 3].toLong() and 0xFF) shl 24)

    @Test
    fun gen4FriendCodeMatchesHeartGoldDwcCrc8() {
        // Verified directly against HeartGold US DWC_GsProfileIdToFriendKey (0x0209FCC8 -> CRC-8 poly 0x07, gamecode "ADAJ")
        assertEquals(0x36, OnlineOverworldBridge.dwcFriendCodeChecksum7(1L))
        assertEquals("2319-2823-3985", OnlineOverworldBridge.formatGen4FriendCode(1L))

        assertEquals(0x37, OnlineOverworldBridge.dwcFriendCodeChecksum7(123456789L))
        assertEquals("2363-4665-8069", OnlineOverworldBridge.formatGen4FriendCode(123456789L))

        assertEquals(0x1C, OnlineOverworldBridge.dwcFriendCodeChecksum7(600000001L))
        assertEquals("1208-5908-4289", OnlineOverworldBridge.formatGen4FriendCode(600000001L))

        assertEquals(0x15, OnlineOverworldBridge.dwcFriendCodeChecksum7(1000000L))
        assertEquals("0901-9531-3216", OnlineOverworldBridge.formatGen4FriendCode(1000000L))

        assertEquals("", OnlineOverworldBridge.formatGen4FriendCode(0L))
    }

    @Test
    fun parseFriendCodePidRoundTripsFormattedCodes() {
        for (pid in listOf(1L, 123456789L, 600000001L, 1000000L, 2147483647L)) {
            val fc = OnlineOverworldBridge.formatGen4FriendCode(pid)
            assertEquals(pid, OnlineOverworldBridge.parseFriendCodePid(fc))
        }
        assertEquals(0L, OnlineOverworldBridge.parseFriendCodePid(""))
        assertEquals(0L, OnlineOverworldBridge.parseFriendCodePid("1234-5678"))
    }

    @Test
    fun encodeGen4NameMapsPeriodTo0x01AE() {
        val enc = OnlineOverworldBridge.encodeGen4Name("A.B")
        assertEquals(0x012B, enc[0]) // 'A'
        assertEquals(0x01AE, enc[1]) // '.' (not 0x01AD ',')
        assertEquals(0x012C, enc[2]) // 'B'
        assertEquals(0xFFFF, enc[3])
        assertEquals(0xFFFF, enc[7])
    }

    @Test
    fun ownershipBitsPreserveOutfitPendingAndDetectNativeWifi() {
        assertFalse(OnlineOverworldBridge.isNativeWifiOwned(enabled = 0, reserved0 = OnlineOverworldBridge.PFO_OWNER_NATIVE_WIFI))
        assertTrue(OnlineOverworldBridge.isNativeWifiOwned(enabled = 1, reserved0 = OnlineOverworldBridge.PFO_OWNER_NATIVE_WIFI))
        assertTrue(
            OnlineOverworldBridge.isNativeWifiOwned(
                enabled = 1,
                reserved0 = OnlineOverworldBridge.PFO_OWNER_NATIVE_WIFI or OnlineOverworldBridge.PFO_OUTFIT_PENDING_BIT,
            ),
        )
        assertFalse(OnlineOverworldBridge.isNativeWifiOwned(enabled = 1, reserved0 = OnlineOverworldBridge.PFO_OWNER_POKEFLOWER))

        val initial = OnlineOverworldBridge.PFO_OUTFIT_PENDING_BIT or OnlineOverworldBridge.PFO_FLAG_LOCAL_WFC_READY
        val claimed = OnlineOverworldBridge.claimPokeFlowerOwner(initial, wfcCapable = true)
        assertEquals(
            OnlineOverworldBridge.PFO_OUTFIT_PENDING_BIT or
                OnlineOverworldBridge.PFO_FLAG_LOCAL_WFC_READY or
                OnlineOverworldBridge.PFO_OWNER_POKEFLOWER or
                OnlineOverworldBridge.PFO_FLAG_PF_WFC_CAPABLE,
            claimed,
        )
        val cleared = OnlineOverworldBridge.clearPokeFlowerOwner(claimed)
        assertEquals(initial, cleared)
    }

    @Test
    fun packRemotePlayerSlotAndPfw1MailboxExactWireLayout() {
        val dsPeer = HubOverworldPlayer(
            playerId = "ds_600000001",
            trainerName = "Ethan",
            mapId = 123,
            x = 20,
            z = 35,
            facing = 2,
            state = 0x80,
            gender = 0,
            spriteTag = 211,
            clientKind = "ds",
            dwcPid = 600000001L,
            friendCode = "1208-5908-4289",
            wfcCapable = true,
        )
        val pfPeer = HubOverworldPlayer(
            playerId = "hgrl_1234_lyra",
            trainerName = "Lyra",
            mapId = 123,
            x = 22,
            z = 36,
            facing = 1,
            state = 0,
            gender = 1,
            spriteTag = 97,
            clientKind = "pokeflower",
            dwcPid = 0L,
            wfcCapable = false,
        )

        val slots = ByteArray(64)
        OnlineOverworldBridge.packRemotePlayerSlot(slots, 0, dsPeer)
        OnlineOverworldBridge.packRemotePlayerSlot(slots, 32, pfPeer)

        // Slot 0: DS hardware peer with WFC PID
        assertEquals(
            OnlineOverworldBridge.PFO_REMOTE_ACTIVE or
                OnlineOverworldBridge.PFO_REMOTE_CLIENT_DS or
                OnlineOverworldBridge.PFO_REMOTE_WFC_CAPABLE or
                OnlineOverworldBridge.PFO_REMOTE_HAS_WFC_PID,
            slots[0x00].toInt() and 0xFF,
        )
        assertEquals(0, slots[0x01].toInt() and 0xFF)
        assertEquals(2, slots[0x02].toInt() and 0xFF)
        assertEquals(0x80, slots[0x03].toInt() and 0xFF)
        assertEquals(123, u16(slots, 0x04))
        assertEquals(20, u16(slots, 0x06))
        assertEquals(35, u16(slots, 0x08))
        assertEquals(211, u16(slots, 0x0A))
        assertEquals(OnlineOverworldBridge.stablePlayerHash("ds_600000001"), u32(slots, 0x0C))

        // Slot 1: PokeFlower peer without WFC PID
        assertEquals(OnlineOverworldBridge.PFO_REMOTE_ACTIVE, slots[0x20].toInt() and 0xFF)
        assertEquals(1, slots[0x21].toInt() and 0xFF)
        assertEquals(97, u16(slots, 0x2A))

        // PFW1 64-byte sidecar layout
        val pfw1 = OnlineOverworldBridge.packPfw1Mailbox(
            localDwcPid = 123456789L,
            wfcCapable = true,
            remote = listOf(dsPeer, pfPeer),
            inFromDwcPid = 600000001L,
        )
        assertEquals(OnlineOverworldBridge.PFOW_MAILBOX_SIZE, pfw1.size)
        assertEquals(OnlineOverworldBridge.PFOW_MAGIC, u32(pfw1, 0x00))
        assertEquals(1, pfw1[0x04].toInt() and 0xFF)
        assertEquals(0x06, pfw1[0x05].toInt() and 0xFF) // hasPid (0x02) | wfcCapable (0x04)
        assertEquals(0x37, pfw1[0x06].toInt() and 0xFF) // checksum7(123456789)
        assertEquals(123456789L, u32(pfw1, 0x08))
        assertEquals(600000001L, u32(pfw1, 0x0C))
        assertEquals(0L, u32(pfw1, 0x10))
        assertEquals(0x1C, pfw1[0x2C].toInt() and 0xFF) // checksum7(600000001)
        assertEquals(0, pfw1[0x2D].toInt() and 0xFF)
        assertEquals(600000001L, u32(pfw1, 0x34))
        assertEquals(0x1C, pfw1[0x38].toInt() and 0xFF)
    }
}
