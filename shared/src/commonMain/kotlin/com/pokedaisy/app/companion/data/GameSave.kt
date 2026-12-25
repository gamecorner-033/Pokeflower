package com.pokedaisy.app.companion.data

import com.pokedaisy.app.companion.data.save.Gen3SaveFile
import com.pokedaisy.app.companion.data.save.Gen3SaveFormat

/**
 * SAVE GAME: the game's own save (not a save state) from the QUICK MENU or HOME, on the original GBA and Game Boy games.
 *
 * GBA: the `SaveGame` special the games' own save clerks run (`lockall; special SaveGame; waitstate; releaseall; end`,
 * Pc.kt's way in), so the game shows its own save window and messages. The app only presses A through them, and only
 * while the script holds the field ([lockFlag]): a press past the unlock would talk to whoever stands in front.
 * VAR_RESULT then says whether it saved.
 *
 * Ruby / Sapphire's "there is a different game file" question starts on YES (Emerald's and FireRed's on NO): the A presses
 * would overwrite another player's save. So the save file's trainer has to be the one playing ([sameTrainer]) before
 * anything starts.
 *
 * Game Boy: SaveGameData itself, called from the overworld loop ([GbField.saveGame]), with nothing on the screen.
 *
 * Checked headless 2026-12-24 on FireRed, LeafGreen, Ruby, Sapphire, Emerald, Red, Yellow, Gold and Crystal: saved,
 * restarted from the file, and the player walks on afterwards.
 */
enum class GameSaveResult {
    /** Saved, with nothing on the game's screen to say so. */
    SAVED,
    /** Saved, and the game said so itself. */
    SHOWN,
    NOT_NOW, IN_BATTLE,
    /** A place the game's own menu has no SAVE in. */
    NOT_HERE,
    /** No save of this player's to save over: their first save is the game's own. */
    OTHER_SAVE,
    NO_BACKUP, FAILED,
}

/** The GBA games' save, found in the running ROM by [gen3GameSave]. */
class Gen3GameSave internal constructor(
    private val pc: PcFns,
    private val varGet: Long,
    /** sLockFieldControls: 1 while a script holds the field. Read as RAM, so it's safe in the middle of a flash write. */
    private val lockFlag: Long,
    private val special: Int,
    private val fireRed: Boolean,
    private val format: Gen3SaveFormat,
) {
    fun locked(g: GameCalls): Boolean = g.read(lockFlag, 1)[0].toInt() != 0

    /** Starts the game's save, [saveFile] being the save as it is on disk; null = started. Emu thread. */
    fun start(cfg: NativeConfig, saveFile: ByteArray, g: GameCalls): GameSaveResult? {
        if (locked(g)) return GameSaveResult.NOT_NOW
        fun block(ptr: Long) = (if (cfg.staticSaveBlocks) ptr else u32le(g.read(ptr, 4), 0)).takeIf { it in 0x02000000L until 0x02040000L }
        val block1 = block(cfg.saveBlock1Ptr) ?: return GameSaveResult.FAILED
        val block2 = block(cfg.saveBlock2Ptr) ?: return GameSaveResult.FAILED
        val map = g.read(block1 + MAP, 2)
        if (gen3NoSaveMap(fireRed, map[0].toInt() and 0xFF, map[1].toInt() and 0xFF)) return GameSaveResult.NOT_HERE
        if (!sameTrainer(saveFile, g.read(block2 + TRAINER_ID, 4))) return GameSaveResult.OTHER_SAVE
        val script = byteArrayOf(0x69, 0x25, special.toByte(), (special shr 8).toByte(), 0x27, 0x6B, 0x02)
        if (!g.write(pc.script, script) || g.call(pc.setupScript, pc.script.toInt()) < 0L) return GameSaveResult.FAILED
        return null
    }

    /** After the script let the field go: whether the game saved (VAR_RESULT; 0 = the player said NO, or it failed). */
    fun saved(g: GameCalls): Boolean = g.call(varGet, VAR_RESULT) > 0L

    private fun sameTrainer(file: ByteArray, id: ByteArray): Boolean {
        val save = (Gen3SaveFile.parse(file, format) as? Gen3SaveFile.Parsed.Ok)?.save ?: return false
        return save.saveBlock2.copyOfRange(TRAINER_ID, TRAINER_ID + 4).contentEquals(id)
    }

    private companion object {
        const val MAP = 4L              // SaveBlock1.location: mapGroup, mapNum
        const val TRAINER_ID = 0xA      // SaveBlock2.playerTrainerId
        const val VAR_RESULT = 0x800D
    }
}

/** Where the games' START menu has no SAVE: link rooms, the Union Room, the Safari Zone, the Battle Pyramid and Pike. */
internal fun gen3NoSaveMap(fireRed: Boolean, group: Int, num: Int): Boolean = if (fireRed) when (group) {
    0 -> num in 0..4
    1 -> num in 63..71
    else -> false
} else when (group) {
    25 -> num in 24..27 || num in 44..60
    26 -> num in 0..3 || num in 11..13 || num == 15 || num in 26..27 || num in 35..39
    else -> false
}

/**
 * [code]'s (the cart's four letters) save on the running ROM, or null: a hack, a Japanese cart (the save editor doesn't
 * read its saves, so whose save it is can't be told), or code that isn't where it should be.
 */
fun gen3GameSave(code: String?, fns: FieldItemFns, read: (addr: Long, len: Int) -> ByteArray): Gen3GameSave? {
    if (!runningRetailGen3 || romGameCode == KAIZO_TEXT) return null
    val format = Gen3SaveFormat.forGameCode(code) ?: return null
    val pc = fns.pc?.takeIf { it.nativeMenu == null } ?: return null
    return runCatching {
        if (!fieldItemCodeMatches(fns, read) || !pcCodeMatches(pc, read)) return null
        val fireRed = format == Gen3SaveFormat.FIRERED_LEAFGREEN
        // SaveGame's place in gSpecials: Emerald's Western carts have three more before it.
        val special = if (format == Gen3SaveFormat.EMERALD) 96 else 93
        val fn = u32le(read(pc.specials + 4L * special, 4), 0)
        if (fn and 1L == 0L || fn !in 0x08000000L until 0x0A000000L || !saveSpecial(fn - 1, fireRed, read)) return null
        Gen3GameSave(pc, fns.varGet, lockFlag(fns, pc, read) ?: return null, special, fireRed, format)
    }.getOrNull()
}

/** SaveGame / Field_AskSaveTheGame: the save dialog set up, then `CreateTask(Task_SaveDialog, 0x50)`. */
private fun saveSpecial(fn: Long, fireRed: Boolean, read: (Long, Int) -> ByteArray): Boolean {
    val b = read(fn, 28)
    fun op(i: Int) = (b[2 * i].toInt() and 0xFF) or ((b[2 * i + 1].toInt() and 0xFF) shl 8)
    fun bl(i: Int) = op(i) and 0xF800 == 0xF000 && op(i + 1) and 0xF800 == 0xF800
    var i = 0
    if (op(i++) != 0xB500 || !bl(i)) return false
    i += 2
    if (fireRed) {
        if (op(i++) != 0x200C || !bl(i) || !bl(i + 2)) return false
        i += 4
    }
    if (op(i++) and 0xFF00 != 0x4800 || op(i++) != 0x2150 || !bl(i)) return false
    i += 2
    return op(i) == 0xBC01 && op(i + 1) == 0x4700
}

/** The byte `ldr r0, =flag; ldrb r0, [r0]; bx lr` reads. */
private fun lockFlag(fns: FieldItemFns, pc: PcFns, read: (Long, Int) -> ByteArray): Long? {
    if (pc.fieldLockFlag != 0L) return pc.fieldLockFlag
    val fn = fns.fieldControlsLocked and 1L.inv()
    if (fn == 0L) return null
    val b = read(fn, 6)
    fun op(i: Int) = (b[2 * i].toInt() and 0xFF) or ((b[2 * i + 1].toInt() and 0xFF) shl 8)
    if (op(0) and 0xFF00 != 0x4800 || op(1) != 0x7800 || op(2) != 0x4770) return null
    val flag = u32le(read(((fn + 4) and 3L.inv()) + 4L * (op(0) and 0xFF), 4), 0)
    return flag.takeIf { it in 0x02000000L until 0x02040000L || it in 0x03000000L until 0x03008000L }
}

/** The original Game Boy games [GbField.saveGame] is offered in (their hacks share its code, and aren't checked). */
val GameKind?.savesFromApp: Boolean get() = this == GameKind.RED || this == GameKind.BLUE || this == GameKind.YELLOW ||
    this == GameKind.GOLD || this == GameKind.SILVER || this == GameKind.CRYSTAL
