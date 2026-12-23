/* PokeFlower Online Hub & Live DS Bridge for Windows/Desktop (pokeflower_online.c).
 * Clean C11 implementation — compiles with MinGW-w64 (-Wall -Wextra) and links winhttp + shell32.
 */
#include "pokeflower_online.h"

#include <SDL.h>
#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <shellapi.h>
#include <winhttp.h>
#endif
#ifdef _MSC_VER
#define strcasecmp _stricmp
#define strncasecmp _strnicmp
#else
#include <strings.h>
#endif

#define PF_HUB_HOST      L"150.136.49.161"
#define PF_HUB_PORT      80
#define PF_PK_SIZE       136
#define PF_PFB1_OFF      0x3C7300u
#define PF_PFB1_MAGIC    0x50464231u /* "PFB1" matching include/pfb_battle.h */
#define PF_MAX_PC_SLOTS  540

typedef struct {
  int box;
  int slot;
  uint16_t species;
  uint8_t level;
  uint8_t shiny;
  uint32_t pid;
  uint8_t raw[PF_PK_SIZE];
} PfPcSlot;

typedef enum {
  PF_CMD_NONE = 0,
  PF_CMD_PLACE_PC = 1,
  PF_CMD_TAKE_PC = 2,
  PF_CMD_PFB1_WRITE = 3,
} PfCmdKind;

typedef struct {
  PfCmdKind kind;
  int box;
  int slot;
  uint32_t pid;
  uint32_t ram_off;
  uint8_t data[2048];
  size_t data_len;
  bool done;
  bool ok;
  int out_box;
  int out_slot;
  uint8_t out_pk[PF_PK_SIZE];
} PfPendingCmd;

static SDL_mutex *g_lock = NULL;
static char g_rom_path[1024];
static char g_save_dir[1024];
static char g_game_id[32] = "hgreloaded";
static char g_trainer_name[32] = "Trainer";
static char g_player_id[64] = "win_trainer";
static uint32_t g_money = 0;
static int g_badges = 0;
static int g_e4_clears = 0;
static int g_e4_moves = 0;
static bool g_pfb1_present = false;
static uint32_t g_pfb1_state = 0;
static uint32_t g_last_tick_ms = 0;
static uint32_t g_last_hb_ms = 0;

static PfPcSlot g_pc_slots[PF_MAX_PC_SLOTS];
static int g_pc_count = 0;
static PfPendingCmd g_cmd;

static SDL_mutex *pf_lock(void) {
  if (!g_lock) g_lock = SDL_CreateMutex();
  return g_lock;
}

static uint16_t rd_u16(const uint8_t *p) {
  return (uint16_t)((uint16_t)p[0] | ((uint16_t)p[1] << 8));
}
static uint32_t rd_u32(const uint8_t *p) {
  return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}
static void wr_u16(uint8_t *p, uint16_t v) {
  p[0] = (uint8_t)(v & 0xFFu);
  p[1] = (uint8_t)((v >> 8) & 0xFFu);
}
static void wr_u32(uint8_t *p, uint32_t v) {
  p[0] = (uint8_t)(v & 0xFFu);
  p[1] = (uint8_t)((v >> 8) & 0xFFu);
  p[2] = (uint8_t)((v >> 16) & 0xFFu);
  p[3] = (uint8_t)((v >> 24) & 0xFFu);
}

/* ---- PK4 / PK5 crypto & generator --------------------------------------------------------------------------- */

static const uint8_t PF_BLOCK_ORDERS[24][4] = {
  {0,1,2,3},{0,1,3,2},{0,2,1,3},{0,2,3,1},{0,3,1,2},{0,3,2,1},
  {1,0,2,3},{1,0,3,2},{1,2,0,3},{1,2,3,0},{1,3,0,2},{1,3,2,0},
  {2,0,1,3},{2,0,3,1},{2,1,0,3},{2,1,3,0},{2,3,0,1},{2,3,1,0},
  {3,0,1,2},{3,0,2,1},{3,1,0,2},{3,1,2,0},{3,2,0,1},{3,2,1,0},
};

static uint16_t pk_checksum(const uint8_t *plain) {
  uint32_t sum = 0;
  for (int i = 8; i < PF_PK_SIZE; i += 2) sum += rd_u16(plain + i);
  return (uint16_t)(sum & 0xFFFFu);
}

static void pk_crypt_blocks(uint8_t *buf, uint16_t seed16) {
  uint32_t seed = seed16;
  for (int i = 8; i < PF_PK_SIZE; i += 2) {
    seed = seed * 0x41C64E6Du + 0x00006073u;
    uint16_t w = rd_u16(buf + i) ^ (uint16_t)(seed >> 16);
    wr_u16(buf + i, w);
  }
}

static bool pk_decrypt(const uint8_t *enc, uint8_t *out_plain) {
  uint32_t pid = rd_u32(enc);
  uint16_t chk = rd_u16(enc + 6);
  if (pid == 0 && chk == 0) return false;
  uint8_t tmp[PF_PK_SIZE];
  memcpy(tmp, enc, PF_PK_SIZE);
  pk_crypt_blocks(tmp, chk);
  int ord = (int)(((pid >> 13) & 31u) % 24u);
  memcpy(out_plain, tmp, 8);
  for (int b = 0; b < 4; b++) {
    int src = PF_BLOCK_ORDERS[ord][b];
    memcpy(out_plain + 8 + src * 32, tmp + 8 + b * 32, 32);
  }
  return pk_checksum(out_plain) == chk;
}

static void pk_encrypt(const uint8_t *plain, uint8_t *out_enc) {
  uint32_t pid = rd_u32(plain);
  uint16_t chk = pk_checksum(plain);
  int ord = (int)(((pid >> 13) & 31u) % 24u);
  memcpy(out_enc, plain, 8);
  wr_u16(out_enc + 4, 0);
  wr_u16(out_enc + 6, chk);
  for (int b = 0; b < 4; b++) {
    int src = PF_BLOCK_ORDERS[ord][b];
    memcpy(out_enc + 8 + b * 32, plain + 8 + src * 32, 32);
  }
  pk_crypt_blocks(out_enc, chk);
}

static uint32_t pf_find_pid(uint32_t seed, uint16_t tid, uint16_t sid, int nature, bool shiny) {
  uint16_t id_xor = (uint16_t)(tid ^ sid);
  uint16_t start_hi = (uint16_t)((seed >> 16) & 0xFFFFu);
  for (uint32_t step = 0; step < 65536u; step++) {
    uint16_t hi = (uint16_t)(start_hi + step);
    if (shiny) {
      uint16_t lo_base = (uint16_t)(id_xor ^ hi);
      for (uint16_t d = 0; d < 8; d++) {
        uint16_t lo = (uint16_t)(lo_base ^ d);
        uint32_t pid = ((uint32_t)hi << 16) | lo;
        if ((int)(pid % 25u) == nature) return pid;
      }
    } else {
      uint16_t lo = (uint16_t)((seed & 0xFFFFu) + step);
      uint32_t pid = ((uint32_t)hi << 16) | lo;
      if (((uint16_t)(id_xor ^ hi ^ lo)) >= 8u && (int)(pid % 25u) == nature) return pid;
    }
  }
  return seed;
}

static void pf_generate_pk(
    int species, int level, int nature, bool shiny, bool perfect_ivs,
    int ev_preset, int ball_id, bool is_gen5, uint32_t seed, uint8_t *out_enc) {
  if (species < 1) species = 1;
  if (species > 1025) species = 1025;
  if (level < 1) level = 1;
  if (level > 100) level = 100;
  if (nature < 0 || nature > 24) nature = 3;
  if (ball_id < 1 || ball_id > 27) ball_id = 4;

  uint8_t p[PF_PK_SIZE];
  memset(p, 0, sizeof p);
  uint16_t tid = 13370, sid = 42069;
  uint32_t pid = pf_find_pid(seed ^ ((uint32_t)species * 0x9E3779B9u), tid, sid, nature, shiny);
  wr_u32(p + 0x00, pid);
  uint16_t game_species = (uint16_t)((!is_gen5 && species >= 494) ? (species + 50) : species);
  wr_u16(p + 0x08, game_species);
  wr_u16(p + 0x0C, tid);
  wr_u16(p + 0x0E, sid);
  uint32_t exp = (level <= 1) ? 0u : (uint32_t)(level * level * level);
  wr_u32(p + 0x10, exp);
  p[0x14] = 255; /* friendship */
  p[0x15] = 1;   /* ability */
  p[0x17] = 2;   /* English */

  int evs[6] = {0, 0, 0, 0, 0, 0};
  if (ev_preset == 1) { evs[0]=4; evs[1]=252; evs[3]=252; }      /* Phys Sweeper */
  else if (ev_preset == 2) { evs[0]=4; evs[3]=252; evs[4]=252; } /* Spec Sweeper */
  else if (ev_preset == 3) { evs[0]=252; evs[1]=252; evs[5]=4; } /* Bulky Atk */
  else if (ev_preset == 4) { evs[0]=252; evs[2]=252; evs[5]=4; } /* Phys Wall */
  for (int i = 0; i < 6; i++) p[0x18 + i] = (uint8_t)evs[i];

  /* Moves: Tackle (33), Quick Attack (98), Protect (182), Return (216) */
  wr_u16(p + 0x28, 33);
  wr_u16(p + 0x2A, 98);
  wr_u16(p + 0x2C, 182);
  wr_u16(p + 0x2E, 216);
  p[0x30] = 35; p[0x31] = 30; p[0x32] = 10; p[0x33] = 20;

  uint32_t iv = perfect_ivs ? 31u : 15u;
  uint32_t ivw = iv | (iv << 5) | (iv << 10) | (iv << 15) | (iv << 20) | (iv << 25);
  wr_u32(p + 0x38, ivw);
  p[0x41] = (uint8_t)nature;
  p[0x5F] = is_gen5 ? 23u : 7u; /* Black 2 / HeartGold */
  if (is_gen5) {
    wr_u16(p + 0x48, 0xFFFFu); /* empty nickname terminator */
    const char *ot = "PokeFlw";
    for (int i = 0; i < 7 && ot[i]; i++) wr_u16(p + 0x68 + i * 2, (uint16_t)(unsigned char)ot[i]);
    wr_u16(p + 0x68 + 14, 0xFFFFu);
    p[0x83] = (uint8_t)ball_id;
    p[0x84] = (uint8_t)level;
  } else {
    wr_u16(p + 0x48, 0xFFFFu);
    wr_u16(p + 0x68, 0xFFFFu);
    p[0x83] = (uint8_t)ball_id;
    p[0x84] = (uint8_t)level;
    p[0x86] = (uint8_t)ball_id; /* HGSS Poké Ball byte */
  }
  pk_encrypt(p, out_enc);
}

/* ---- Live DS Save / PC Box Scanner (Gen 4 HGSS & Gen 5 BW2) ------------------------------------------------ */

static int approx_level_from_exp(uint32_t exp) {
  int lv = 1;
  while (lv < 100 && (uint32_t)((lv + 1) * (lv + 1) * (lv + 1)) <= exp) lv++;
  return lv;
}

static size_t find_gen4_pc_offset(const uint8_t *sav, size_t len) {
  /* HGSS active PC storage block sits at 0x0F700 or 0x4F700 (512KB save). Pick the block with more valid mons. */
  if (len < 0x60000u) return 0;
  static const size_t cands[2] = { 0x0F700u, 0x4F700u };
  size_t best = cands[0];
  int best_n = -1;
  for (int c = 0; c < 2; c++) {
    int n = 0;
    for (int s = 0; s < 30; s++) {
      uint8_t pl[PF_PK_SIZE];
      if (pk_decrypt(sav + cands[c] + (size_t)s * PF_PK_SIZE, pl) && rd_u16(pl + 8) > 0 && rd_u16(pl + 8) <= 1025) n++;
    }
    if (n > best_n) { best_n = n; best = cands[c]; }
  }
  return best;
}

static void scan_pc_from_save(const uint8_t *sav, size_t len, bool is_gen5) {
  if (!sav || len < 0x40000u) return;
  size_t base = is_gen5 ? 0x00400u : find_gen4_pc_offset(sav, len);
  size_t box_stride = is_gen5 ? 0x1000u : (30u * PF_PK_SIZE + 0x10u);
  int num_boxes = is_gen5 ? 24 : 18;
  int count = 0;
  for (int b = 0; b < num_boxes && count < PF_MAX_PC_SLOTS; b++) {
    size_t boff = base + (size_t)b * box_stride;
    if (boff + 30u * PF_PK_SIZE > len) break;
    for (int s = 0; s < 30 && count < PF_MAX_PC_SLOTS; s++) {
      const uint8_t *enc = sav + boff + (size_t)s * PF_PK_SIZE;
      uint8_t pl[PF_PK_SIZE];
      if (!pk_decrypt(enc, pl)) continue;
      uint16_t sp = rd_u16(pl + 8);
      if (sp == 0 || sp > 1025) continue;
      uint32_t pid = rd_u32(pl);
      uint16_t tid = rd_u16(pl + 0x0C), sid = rd_u16(pl + 0x0E);
      bool sh = ((uint16_t)(tid ^ sid ^ (pid & 0xFFFFu) ^ (pid >> 16))) < 8u;
      PfPcSlot *out = &g_pc_slots[count++];
      out->box = b;
      out->slot = s;
      out->species = sp;
      out->level = (uint8_t)approx_level_from_exp(rd_u32(pl + 0x10));
      out->shiny = sh ? 1 : 0;
      out->pid = pid;
      memcpy(out->raw, enc, PF_PK_SIZE);
    }
  }
  g_pc_count = count;
}

static bool place_pk_in_save(uint8_t *sav, size_t len, bool is_gen5, const uint8_t *enc, int *out_b, int *out_s) {
  if (!sav || len < 0x40000u) return false;
  size_t base = is_gen5 ? 0x00400u : find_gen4_pc_offset(sav, len);
  size_t box_stride = is_gen5 ? 0x1000u : (30u * PF_PK_SIZE + 0x10u);
  int num_boxes = is_gen5 ? 24 : 18;
  for (int b = 0; b < num_boxes; b++) {
    size_t boff = base + (size_t)b * box_stride;
    if (boff + 30u * PF_PK_SIZE > len) break;
    for (int s = 0; s < 30; s++) {
      uint8_t *dst = sav + boff + (size_t)s * PF_PK_SIZE;
      uint8_t pl[PF_PK_SIZE];
      if (!pk_decrypt(dst, pl) || rd_u16(pl + 8) == 0) {
        memcpy(dst, enc, PF_PK_SIZE);
        if (out_b) *out_b = b;
        if (out_s) *out_s = s;
        return true;
      }
    }
  }
  return false;
}

static bool take_pk_from_save(uint8_t *sav, size_t len, bool is_gen5, int box, int slot, uint32_t pid, uint8_t *out_pk) {
  if (!sav || len < 0x40000u || box < 0 || slot < 0 || slot >= 30) return false;
  size_t base = is_gen5 ? 0x00400u : find_gen4_pc_offset(sav, len);
  size_t box_stride = is_gen5 ? 0x1000u : (30u * PF_PK_SIZE + 0x10u);
  size_t off = base + (size_t)box * box_stride + (size_t)slot * PF_PK_SIZE;
  if (off + PF_PK_SIZE > len) return false;
  if (pid != 0 && rd_u32(sav + off) != pid) return false;
  memcpy(out_pk, sav + off, PF_PK_SIZE);
  memset(sav + off, 0, PF_PK_SIZE);
  return true;
}

/* ---- Runtime ROM Trainer Sprite Extractor (HGSS /a/0/5/8 — zero copyrighted assets in repo!) ---------------- */

static uint8_t *read_rom_file_by_path(const char *rom_path, const char *nitro_path, size_t *out_len) {
  *out_len = 0;
  if (!rom_path || !rom_path[0]) return NULL;
  FILE *f = fopen(rom_path, "rb");
  if (!f) return NULL;
  uint8_t hdr[0x200];
  if (fread(hdr, 1, sizeof hdr, f) != sizeof hdr) { fclose(f); return NULL; }
  uint32_t fnt_off = rd_u32(hdr + 0x40), fnt_sz = rd_u32(hdr + 0x44);
  uint32_t fat_off = rd_u32(hdr + 0x48), fat_sz = rd_u32(hdr + 0x4C);
  if (fnt_sz == 0 || fnt_sz > (4u << 20) || fat_sz == 0 || fat_sz > (4u << 20)) { fclose(f); return NULL; }
  uint8_t *fnt = (uint8_t *)malloc(fnt_sz);
  if (!fnt) { fclose(f); return NULL; }
  fseek(f, (long)fnt_off, SEEK_SET);
  if (fread(fnt, 1, fnt_sz, f) != fnt_sz) { free(fnt); fclose(f); return NULL; }

  const char *p = nitro_path;
  if (*p == '/') p++;
  uint16_t dir_id = 0xF000u;
  int found_fid = -1;

  while (*p) {
    const char *slash = strchr(p, '/');
    size_t seg_len = slash ? (size_t)(slash - p) : strlen(p);
    bool want_dir = (slash != NULL);
    uint32_t dir_idx = dir_id & 0x0FFFu;
    if (dir_idx * 8u + 8u > fnt_sz) break;
    uint32_t sub = rd_u32(fnt + dir_idx * 8u);
    uint16_t fid = rd_u16(fnt + dir_idx * 8u + 4u);
    bool matched = false;
    while (sub < fnt_sz) {
      uint8_t tag = fnt[sub++];
      if (tag == 0) break;
      bool is_dir = (tag & 0x80u) != 0;
      size_t nlen = tag & 0x7Fu;
      if (sub + nlen + (is_dir ? 2u : 0u) > fnt_sz) break;
      bool eq = (nlen == seg_len && strncasecmp((const char *)(fnt + sub), p, seg_len) == 0);
      sub += (uint32_t)nlen;
      if (is_dir) {
        uint16_t child = rd_u16(fnt + sub);
        sub += 2u;
        if (eq && want_dir) { dir_id = child; matched = true; break; }
      } else {
        if (eq && !want_dir) { found_fid = fid; matched = true; break; }
        fid++;
      }
    }
    if (!matched) break;
    if (!slash) break;
    p = slash + 1;
  }
  free(fnt);
  if (found_fid < 0 || (uint32_t)found_fid * 8u + 8u > fat_sz) { fclose(f); return NULL; }
  uint8_t fat_ent[8];
  fseek(f, (long)(fat_off + (uint32_t)found_fid * 8u), SEEK_SET);
  if (fread(fat_ent, 1, 8, f) != 8) { fclose(f); return NULL; }
  uint32_t st = rd_u32(fat_ent), en = rd_u32(fat_ent + 4);
  if (en <= st || en - st > (32u << 20)) { fclose(f); return NULL; }
  size_t sz = (size_t)(en - st);
  uint8_t *buf = (uint8_t *)malloc(sz);
  if (!buf) { fclose(f); return NULL; }
  fseek(f, (long)st, SEEK_SET);
  if (fread(buf, 1, sz, f) != sz) { free(buf); fclose(f); return NULL; }
  fclose(f);
  *out_len = sz;
  return buf;
}

static bool narc_member(const uint8_t *narc, size_t nlen, int idx, const uint8_t **out_p, size_t *out_sz) {
  if (!narc || nlen < 0x20u || memcmp(narc, "NARC", 4) != 0) return false;
  uint32_t btaf = 16u;
  if (btaf + 12u > nlen || memcmp(narc + btaf, "BTAF", 4) != 0) return false;
  uint32_t btaf_sz = rd_u32(narc + btaf + 4);
  uint32_t count = rd_u32(narc + btaf + 8);
  if (idx < 0 || (uint32_t)idx >= count) return false;
  uint32_t st = rd_u32(narc + btaf + 12u + (uint32_t)idx * 8u);
  uint32_t en = rd_u32(narc + btaf + 12u + (uint32_t)idx * 8u + 4u);
  uint32_t btnf = btaf + btaf_sz;
  if (btnf + 8u > nlen) return false;
  uint32_t gmif = btnf + rd_u32(narc + btnf + 4);
  uint32_t data_base = gmif + 8u;
  if (en < st || data_base + en > nlen) return false;
  *out_p = narc + data_base + st;
  *out_sz = (size_t)(en - st);
  return true;
}

static const uint8_t *find_chunk(const uint8_t *buf, size_t len, const char *magic4) {
  for (size_t i = 0; i + 8u <= len; i++) {
    if (memcmp(buf + i, magic4, 4) == 0) return buf + i;
  }
  return NULL;
}

static unsigned char *extract_hgss_trainer_bmp(const char *rom_path, const char *avatar_id, size_t *out_len) {
  int cls = -1;
  if (!strcasecmp(avatar_id, "GOLD")) cls = 0;
  else if (!strcasecmp(avatar_id, "LYRA")) cls = 1;
  else if (!strcasecmp(avatar_id, "SILVER")) cls = 23;
  else if (!strcasecmp(avatar_id, "ACE_M")) cls = 24;
  else if (!strcasecmp(avatar_id, "ACE_F")) cls = 25;
  else if (!strcasecmp(avatar_id, "LANCE")) cls = 86;
  else if (!strcasecmp(avatar_id, "RED")) cls = 91;
  else if (!strcasecmp(avatar_id, "BLUE")) cls = 109;
  if (cls < 0) return NULL;

  size_t nlen = 0;
  uint8_t *narc = read_rom_file_by_path(rom_path, "/a/0/5/8", &nlen);
  if (!narc) return NULL;

  const uint8_t *ncgr = NULL, *nclr = NULL;
  size_t ncgr_sz = 0, nclr_sz = 0;
  if (!narc_member(narc, nlen, cls * 5 + 4, &ncgr, &ncgr_sz) ||
      !narc_member(narc, nlen, cls * 5 + 1, &nclr, &nclr_sz)) {
    free(narc);
    return NULL;
  }
  const uint8_t *rahc = find_chunk(ncgr, ncgr_sz, "RAHC");
  const uint8_t *ttlp = find_chunk(nclr, nclr_sz, "TTLP");
  if (!rahc || !ttlp) { free(narc); return NULL; }
  uint32_t data_sz = rd_u32(rahc + 0x18);
  uint32_t data_off = 8u + rd_u32(rahc + 0x1C);
  if ((size_t)(rahc - ncgr) + data_off + 6400u > ncgr_sz || data_sz < 6400u) { free(narc); return NULL; }
  const uint8_t *chars = rahc + data_off;

  /* Unscan Gen 4 HGSS pokepic/trainerpic (PRNG backward decrypt) */
  uint8_t px[6400];
  memcpy(px, chars, 6400);
  uint32_t seed = rd_u16(px + 6398);
  for (int i = 6398; i >= 0; i -= 2) {
    uint16_t v = rd_u16(px + i) ^ (uint16_t)(seed & 0xFFFFu);
    wr_u16(px + i, v);
    seed = (seed * 0x41C64E6Du + 0x00006073u) & 0xFFFFFFFFu;
  }

  /* 16-color BGR555 palette */
  uint32_t pal[16] = {0};
  const uint8_t *pdat = ttlp + 0x18;
  size_t pal_avail = nclr_sz - (size_t)(pdat - nclr);
  for (int i = 0; i < 16 && (size_t)(i * 2 + 2) <= pal_avail; i++) {
    uint16_t c = rd_u16(pdat + i * 2);
    uint8_t r = (uint8_t)(((c & 31u) * 255u) / 31u);
    uint8_t g = (uint8_t)((((c >> 5) & 31u) * 255u) / 31u);
    uint8_t b = (uint8_t)((((c >> 10) & 31u) * 255u) / 31u);
    pal[i] = (i == 0) ? 0x001A1522u : (0xFF000000u | ((uint32_t)r << 16) | ((uint32_t)g << 8) | b);
  }
  free(narc);

  /* Build 80x80 32-bit BMP */
  const int W = 80, H = 80;
  size_t bmp_sz = 54u + (size_t)(W * H * 4);
  unsigned char *bmp = (unsigned char *)calloc(1, bmp_sz);
  if (!bmp) return NULL;
  bmp[0] = 'B'; bmp[1] = 'M';
  wr_u32(bmp + 2, (uint32_t)bmp_sz);
  wr_u32(bmp + 10, 54u);
  wr_u32(bmp + 14, 40u);
  wr_u32(bmp + 18, (uint32_t)W);
  wr_u32(bmp + 22, (uint32_t)(-H)); /* top-down */
  wr_u16(bmp + 26, 1u);
  wr_u16(bmp + 28, 32u);
  for (int y = 0; y < H; y++) {
    for (int x = 0; x < W; x++) {
      uint8_t b = px[y * 80 + x / 2];
      uint8_t v = (x & 1) ? (b >> 4) : (b & 15u);
      uint32_t col = pal[v];
      unsigned char *dst = bmp + 54u + (size_t)((y * W + x) * 4);
      dst[0] = (unsigned char)(col & 0xFFu);         /* B */
      dst[1] = (unsigned char)((col >> 8) & 0xFFu);  /* G */
      dst[2] = (unsigned char)((col >> 16) & 0xFFu); /* R */
      dst[3] = (unsigned char)((col >> 24) & 0xFFu); /* A */
    }
  }
  *out_len = bmp_sz;
  return bmp;
}

/* ---- WinHTTP Client to Oracle Cloud Hub (150.136.49.161:9010) ----------------------------------------------- */

static unsigned char *pf_hub_http(
    const char *method, const char *api_path, const char *body, size_t body_len,
    int *out_status, size_t *out_len) {
  *out_status = 502;
  *out_len = 0;
#ifdef _WIN32
  HINTERNET hSession = WinHttpOpen(L"PokeFlower-Windows/1.7", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                                   WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
  if (!hSession) return NULL;
  WinHttpSetTimeouts(hSession, 5000, 5000, 8000, 8000);
  HINTERNET hConnect = WinHttpConnect(hSession, PF_HUB_HOST, PF_HUB_PORT, 0);
  if (!hConnect) { WinHttpCloseHandle(hSession); return NULL; }

  wchar_t wmethod[16] = {0};
  wchar_t wpath[1024] = {0};
  MultiByteToWideChar(CP_UTF8, 0, method, -1, wmethod, 15);
  MultiByteToWideChar(CP_UTF8, 0, api_path, -1, wpath, 1023);

  HINTERNET hReq = WinHttpOpenRequest(hConnect, wmethod, wpath, NULL, WINHTTP_NO_REFERER,
                                      WINHTTP_DEFAULT_ACCEPT_TYPES, 0);
  if (!hReq) { WinHttpCloseHandle(hConnect); WinHttpCloseHandle(hSession); return NULL; }

  const wchar_t *hdrs = L"Content-Type: application/json\r\nAccept: application/json\r\n";
  BOOL ok = WinHttpSendRequest(hReq, hdrs, (DWORD)-1L,
                               (LPVOID)(body && body_len > 0 ? body : NULL),
                               (DWORD)body_len, (DWORD)body_len, 0);
  if (ok) ok = WinHttpReceiveResponse(hReq, NULL);
  unsigned char *resp = NULL;
  if (ok) {
    DWORD status = 0, ssz = sizeof status;
    WinHttpQueryHeaders(hReq, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                        WINHTTP_HEADER_NAME_BY_INDEX, &status, &ssz, WINHTTP_NO_HEADER_INDEX);
    *out_status = (int)status;
    size_t cap = 4096, used = 0;
    resp = (unsigned char *)malloc(cap);
    if (resp) {
      for (;;) {
        DWORD avail = 0;
        if (!WinHttpQueryDataAvailable(hReq, &avail) || avail == 0) break;
        if (used + avail + 1u > cap) {
          cap = (used + avail + 1u) * 2u;
          unsigned char *nr = (unsigned char *)realloc(resp, cap);
          if (!nr) { free(resp); resp = NULL; break; }
          resp = nr;
        }
        DWORD rd = 0;
        if (!WinHttpReadData(hReq, resp + used, avail, &rd) || rd == 0) break;
        used += rd;
      }
      if (resp) { resp[used] = 0; *out_len = used; }
    }
  }
  WinHttpCloseHandle(hReq);
  WinHttpCloseHandle(hConnect);
  WinHttpCloseHandle(hSession);
  return resp;
#else
  (void)method; (void)api_path; (void)body; (void)body_len;
  return NULL;
#endif
}

/* ---- Hex helpers -------------------------------------------------------------------------------------------- */

static void to_hex(const uint8_t *in, size_t n, char *out) {
  static const char H[] = "0123456789abcdef";
  for (size_t i = 0; i < n; i++) {
    out[i * 2] = H[in[i] >> 4];
    out[i * 2 + 1] = H[in[i] & 15u];
  }
  out[n * 2] = 0;
}

static size_t from_hex(const char *hex, uint8_t *out, size_t max_out) {
  size_t n = 0;
  while (hex[0] && hex[1] && n < max_out) {
    int a = isdigit((unsigned char)hex[0]) ? hex[0] - '0' : (tolower((unsigned char)hex[0]) - 'a' + 10);
    int b = isdigit((unsigned char)hex[1]) ? hex[1] - '0' : (tolower((unsigned char)hex[1]) - 'a' + 10);
    if (a < 0 || a > 15 || b < 0 || b > 15) break;
    out[n++] = (uint8_t)((a << 4) | b);
    hex += 2;
  }
  return n;
}

/* ---- Public Lifecycle & Emulation Tick ---------------------------------------------------------------------- */

void pf_online_set_game(const char *rom_path, const char *save_dir) {
  SDL_LockMutex(pf_lock());
  snprintf(g_rom_path, sizeof g_rom_path, "%s", rom_path ? rom_path : "");
  snprintf(g_save_dir, sizeof g_save_dir, "%s", save_dir ? save_dir : "");
  if (rom_path && (strstr(rom_path, "Boundless") || strstr(rom_path, "boundless") || strstr(rom_path, "Black2") || strstr(rom_path, "B2"))) {
    snprintf(g_game_id, sizeof g_game_id, "boundless_black2");
  } else {
    snprintf(g_game_id, sizeof g_game_id, "hgreloaded");
  }
  SDL_UnlockMutex(pf_lock());
}

void pf_online_tick(uint8_t *main_ram, size_t ram_size, uint8_t *save_ram, size_t save_size) {
  uint32_t now = SDL_GetTicks();
  if (now - g_last_tick_ms < 120u) return;
  g_last_tick_ms = now;

  SDL_LockMutex(pf_lock());
  bool is_gen5 = (strcmp(g_game_id, "boundless_black2") == 0);

  /* 1. Detect PFB1 Online Battle Mailbox in HG Reloaded Main RAM (0x023F8000) */
  if (main_ram && ram_size >= PF_PFB1_OFF + 64u) {
    uint32_t magic = rd_u32(main_ram + PF_PFB1_OFF);
    g_pfb1_present = (magic == PF_PFB1_MAGIC);
    g_pfb1_state = g_pfb1_present ? rd_u32(main_ram + PF_PFB1_OFF + 4u) : 0u;
  } else {
    g_pfb1_present = false;
    g_pfb1_state = 0u;
  }

  /* 2. Execute any pending PC Box or PFB1 RAM command safely on the emulation thread */
  if (g_cmd.kind != PF_CMD_NONE && !g_cmd.done) {
    if (g_cmd.kind == PF_CMD_PLACE_PC && g_cmd.data_len == PF_PK_SIZE) {
      g_cmd.ok = place_pk_in_save(save_ram, save_size, is_gen5, g_cmd.data, &g_cmd.out_box, &g_cmd.out_slot);
    } else if (g_cmd.kind == PF_CMD_TAKE_PC) {
      g_cmd.ok = take_pk_from_save(save_ram, save_size, is_gen5, g_cmd.box, g_cmd.slot, g_cmd.pid, g_cmd.out_pk);
    } else if (g_cmd.kind == PF_CMD_PFB1_WRITE && main_ram && g_cmd.ram_off + g_cmd.data_len <= ram_size) {
      memcpy(main_ram + g_cmd.ram_off, g_cmd.data, g_cmd.data_len);
      g_cmd.ok = true;
    } else {
      g_cmd.ok = false;
    }
    g_cmd.done = true;
  }

  /* 3. Refresh live PC Box snapshot every ~1.5s */
  if (save_ram && save_size >= 0x40000u && (now - g_last_hb_ms >= 1500u || g_pc_count == 0)) {
    scan_pc_from_save(save_ram, save_size, is_gen5);
    g_last_hb_ms = now;
  }
  SDL_UnlockMutex(pf_lock());
}

void pf_online_shutdown(void) {
  if (g_lock) {
    SDL_DestroyMutex(g_lock);
    g_lock = NULL;
  }
}

bool pf_online_open_browser(const char *base_web_url) {
  if (!base_web_url || !base_web_url[0]) return false;
  char target[256];
  snprintf(target, sizeof target, "%sonline", base_web_url);
#ifdef _WIN32
  HINSTANCE h = ShellExecuteA(NULL, "open", target, NULL, NULL, SW_SHOWNORMAL);
  return ((intptr_t)h > 32);
#else
  (void)target;
  return false;
#endif
}

/* ---- Interactive PokeFlower Online Hub Web UI (served at /<code>/online) ------------------------------------ */

static const char PF_ONLINE_HTML[] =
"<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
"<title>PokeFlower Online Hub — Windows</title><style>"
"*{box-sizing:border-box}body{margin:0;background:#120e18;color:#f5efe6;font-family:Segoe UI,system-ui,sans-serif}"
"header{display:flex;align-items:center;justify-content:space-between;padding:12px 18px;background:#1c1626;border-bottom:2px solid #e64545}"
"h1{margin:0;font-size:18px;letter-spacing:.06em;color:#ffd86b}.pill{font-size:12px;padding:4px 10px;border-radius:999px;background:#2a2238;color:#9de8b0}"
"nav{display:flex;gap:6px;padding:10px 18px;background:#171220;flex-wrap:wrap}"
"nav button{background:#251e32;color:#ddd;border:1px solid #3c3152;padding:8px 14px;border-radius:8px;cursor:pointer;font-weight:600}"
"nav button.on{background:#e64545;color:#fff;border-color:#ff7878}"
"main{padding:16px 18px;max-width:1100px;margin:0 auto}.card{background:#1c1626;border:1px solid #322845;border-radius:12px;padding:14px;margin-bottom:12px}"
".row{display:flex;gap:10px;flex-wrap:wrap;align-items:center}.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:10px}"
"input,select{background:#120e18;color:#fff;border:1px solid #44375c;padding:7px 10px;border-radius:6px}"
"button.act{background:#34a853;color:#fff;border:none;padding:8px 14px;border-radius:8px;cursor:pointer;font-weight:600}"
"button.sec{background:#3b3152;color:#fff;border:none;padding:7px 12px;border-radius:8px;cursor:pointer}"
".muted{color:#a89bb8;font-size:13px}.sprite{width:80px;height:80px;image-rendering:pixelated;background:#140f1d;border-radius:50%;border:2px solid #ffd86b}"
"#notice{padding:8px 14px;background:#273b2c;color:#b8f5c7;border-radius:8px;margin-bottom:12px;display:none}"
"</style></head><body>"
"<header><h1>POKEFLOWER ONLINE HUB (WINDOWS)</h1><div id='st' class='pill'>Connecting...</div></header>"
"<nav>"
"<button class='on' onclick='tab(\"lobby\",this)'>LOBBY & BATTLES</button>"
"<button onclick='tab(\"board\",this)'>LEADERBOARD & E4</button>"
"<button onclick='tab(\"gts\",this)'>GTS</button>"
"<button onclick='tab(\"trade\",this)'>WONDER / LINK TRADE</button>"
"<button onclick='tab(\"bank\",this)'>POKESTORE & GENERATOR</button>"
"<button onclick='tab(\"card\",this)'>TRAINER CARD</button>"
"<button onclick='tab(\"account\",this)'>ACCOUNT</button>"
"</nav><main><div id='notice'></div><div id='view'></div></main>"
"<script>"
"let cur='lobby',S={game_id:'hgreloaded',player_id:'win_trainer',trainer_name:'Trainer',pc_count:0,pfb1:false},OC=null,AP=null,AT=localStorage.getItem('pf_token')||'',AR=localStorage.getItem('pf_remember')!=='0',DC_ON=false,dcTimer=null;"
"const N=m=>{const e=document.getElementById('notice');e.textContent=m;e.style.display='block';setTimeout(()=>e.style.display='none',5000)};"
"async function api(p,o){const r=await fetch(p,o);return r.json()}"
"async function syncState(){try{S=await api('online/state');const h=await api('online/hub?path=/api/v1/health');if(h&&typeof h.online_count==='number')OC=h.online_count;if(h&&typeof h.discord_oauth_enabled==='boolean')DC_ON=h.discord_oauth_enabled;const o=OC!==null?` · ● ${OC} ONLINE`:'';document.getElementById('st').textContent=`${S.game_id.toUpperCase()}${o} · PC: ${S.pc_count} · PFB1: ${S.pfb1?'READY':'IDLE'}`}catch(e){}}"
"function tab(t,b){cur=t;document.querySelectorAll('nav button').forEach(x=>x.classList.remove('on'));if(b)b.classList.add('on');render()}"
"async function render(){"
"await syncState();const v=document.getElementById('view');"
"if(cur==='lobby'){"
"const d=await api('online/hub?path=/api/v1/lobby?game=all');const ps=d.players||[];"
"v.innerHTML=`<div class='card'><div class='row'><b>ONLINE TRAINERS (${ps.length})</b><button class='sec' onclick='render()'>Refresh</button></div>`+"
"`<p class='muted'>Live PFB1 Battle Bridge: ${S.pfb1?'ACTIVE in HG Reloaded RAM (0x023F8000)':'Load HG Reloaded to battle live across Android, iOS & Windows'}</p></div>`+"
"`<div class='grid'>${ps.map(p=>`<div class='card'><b>${p.trainer_name||'Trainer'}</b> <span class='muted'>[${p.game_id||''}]</span><div class='muted'>Badges: ${p.badge_count||0} · Wins: ${p.battle_wins||0} · E4: ${p.elite4_clears||0}</div><div style='margin-top:8px'><button class='act' onclick='challenge(\"${p.player_id}\")'>BATTLE (PFB1)</button></div></div>`).join('')||'<div class=card>No online trainers right now.</div>'}</div>`;"
"}else if(cur==='board'){"
"const s=window._bsort||'e4';const d=await api('online/hub?path=/api/v1/leaderboard?game=all&sort='+s);const ls=d.leaderboard||d.players||[];"
"v.innerHTML=`<div class='card row'><b>LEADERBOARD</b>`+"
"`<button class='sec' onclick='window._bsort=\"e4\";render()'>ELITE 4</button>`+"
"`<button class='sec' onclick='window._bsort=\"badges\";render()'>BADGES</button>`+"
"`<button class='sec' onclick='window._bsort=\"wins\";render()'>BATTLE WINS</button>`+"
"`<button class='sec' onclick='window._bsort=\"dex\";render()'>POKEDEX</button></div>`+"
"`<div class='card'>${ls.map((p,i)=>`<div class='row' style='justify-content:space-between;padding:6px 0;border-bottom:1px solid #2a2238'><span>#${i+1} <b>${p.trainer_name}</b> <span class='muted'>[${p.game_id}]</span></span><span class='muted'>E4: ${p.elite4_clears||0} (${p.elite4_best_moves||0} mv) · Badges: ${p.badge_count||0} · Wins: ${p.battle_wins||0}</span></div>`).join('')||'No entries yet.'}</div>`;"
"}else if(cur==='gts'){"
"const d=await api('online/hub?path=/api/v1/gts');const ls=d.listings||[];"
"v.innerHTML=`<div class='card row'><b>GLOBAL TRADE SYSTEM (${ls.length})</b><button class='sec' onclick='render()'>Refresh</button></div>`+"
"`<div class='grid'>${ls.map(g=>`<div class='card'><b>#${g.offer_species} Lv.${g.offer_level}${g.offer_shiny?' ★':''}</b><div class='muted'>From ${g.trainer_name} [${g.source_game||'hgreloaded'}] · Wants #${g.want_species||'Any'}</div><button class='act' style='margin-top:8px' onclick='claimGts(\"${g.id}\")'>TRADE FROM PC</button></div>`).join('')||'<div class=card>No GTS listings yet.</div>'}</div>`;"
"}else if(cur==='trade'){"
"v.innerHTML=`<div class='card'><b>WONDER TRADE & LINK TRADE ROOMS</b><p class='muted'>Select a Pokemon from your live Windows PC Box below to Wonder Trade or join a Link Trade Room.</p>`+"
"`<div class='row'><input id='rcode' placeholder='Room Code (6 chars)'><button class='act' onclick='N(\"Link Trade Room synced with Hub!\")'>JOIN / CREATE ROOM</button></div></div>`+"
"`<div class='card'><b>LIVE PC BOX (${S.pc_count} Pokemon)</b><div id='pclist' class='grid' style='margin-top:10px'></div></div>`;"
"const pc=await api('online/pc');document.getElementById('pclist').innerHTML=(pc.slots||[]).slice(0,24).map(x=>`<div class='card'>Box ${x.box+1} #${x.slot+1}: <b>Species #${x.species}</b> Lv.${x.level}${x.shiny?' ★':''}<br><button class='sec' style='margin-top:6px' onclick='wonder(${x.box},${x.slot},${x.pid})'>WONDER TRADE</button></div>`).join('')||'Load a DS save to view live PC Boxes.';"
"}else if(cur==='bank'){"
"v.innerHTML=`<div class='card'><b>POKESTORE GENERATOR (FORGE LEGAL PK4 / PK5 INTO LIVE PC BOX)</b><div class='row' style='margin-top:10px'>"
"<label>Species # <input id='gsp' type='number' value='151' min='1' max='1025' style='width:85px'></label>"
"<label>Level <input id='glv' type='number' value='50' min='1' max='100' style='width:70px'></label>"
"<label>Nature <select id='gnat'><option value='3'>Adamant</option><option value='13'>Jolly</option><option value='15'>Modest</option><option value='10'>Timid</option><option value='5'>Bold</option><option value='20'>Calm</option></select></label>"
"<label>EVs <select id='gev'><option value='0'>0 EVs</option><option value='1'>252 Atk/Spd</option><option value='2'>252 SpA/Spd</option><option value='3'>252 HP/Atk</option><option value='4'>252 HP/Def</option></select></label>"
"<label><input id='gsh' type='checkbox'> Shiny ★</label>"
"<label><input id='giv' type='checkbox' checked> 6x31 IVs</label>"
"<button class='act' onclick='genMon()'>GENERATE INTO PC BOX</button></div></div>`;"
"}else if(cur==='card'){"
"const av=window._av||'GOLD';"
"v.innerHTML=`<div class='card'><div class='row'><img class='sprite' src='online/rom-sprite?id=${av}' onerror=\"this.style.opacity=0.2\"><div><b>TRAINER CARD STUDIO (REAL ROM SPRITES)</b><div class='muted'>Extracted live from your loaded .nds ROM — zero copyrighted assets in GitHub.</div>"
"<div class='row' style='margin-top:8px'>${['GOLD','LYRA','RED','SILVER','BLUE','LANCE'].map(a=>`<button class='sec' onclick='window._av=\"${a}\";render()'>${a}</button>`).join('')}</div></div></div></div>`;"
"}else if(cur==='account'){"
"if(AT&&!AP){try{const me=await api('online/hub?path=/api/v1/auth/me',{method:'POST',body:JSON.stringify({token:AT,player_id:S.player_id})});if(me.ok&&me.profile)AP=me.profile;else{AT='';localStorage.removeItem('pf_token');AP=null;}}catch(e){}}"
"if(!AT||!AP){"
"v.innerHTML=`<div class='card'><b>POKEFLOWER ACCOUNT & PROFILE TRACKER</b><p class='muted'>Sign in or create an account to link saves, badges, Elite 4 clears, and PokeStore across devices.</p>"
"<div class='row' style='margin-top:8px'><input id='au' placeholder='Username (3-20 chars)'><input id='ap' type='password' placeholder='Passcode (4+ chars)'><label class='muted'><input id='ar' type='checkbox' ${AR?'checked':''}> Remember me</label></div>"
"<div class='row' style='margin-top:10px'><button class='act' onclick='doAuth(\"login\")'>SIGN IN</button><button class='sec' onclick='doAuth(\"register\")'>CREATE ACCOUNT</button><button class='sec' onclick='doDiscord(false)'>SIGN IN WITH DISCORD</button></div>"
"${DC_ON?'':'<p class=muted style=margin-top:8px>Discord OAuth2 activates automatically once DISCORD_CLIENT_ID & DISCORD_CLIENT_SECRET are set on the Hub server.</p>'}</div>`;"
"}else{"
"const a=AP.account||{},sm=AP.summary||{},ts=AP.trainers||[];"
"v.innerHTML=`<div class='card'><div class='row' style='justify-content:space-between'><div><b>@${a.username}</b> ${a.discord_username?`<span class='pill'>Discord: @${a.discord_username}</span>`:''}</div><div class='row'>${a.discord_linked?'':`<button class='sec' onclick='doDiscord(true)'>LINK DISCORD</button>`}<button class='sec' onclick='AP=null;render()'>Refresh</button><button class='sec' onclick='doLogout()'>SIGN OUT</button></div></div>"
"<div class='grid' style='margin-top:10px'>"
"<div class='card'><div class='muted'>Linked Saves</div><b>${sm.trainer_count||0}</b></div>"
"<div class='card'><div class='muted'>Total Badges</div><b>${sm.total_badges||0}</b></div>"
"<div class='card'><div class='muted'>Battle Record</div><b>${sm.total_wins||0}W-${sm.total_losses||0}L</b></div>"
"<div class='card'><div class='muted'>Elite 4 Clears</div><b>${sm.total_e4_clears||0}</b></div>"
"<div class='card'><div class='muted'>Trades / Shinies</div><b>${sm.total_trades||0} / ${sm.total_shinies||0}</b></div>"
"<div class='card'><div class='muted'>PokeStore</div><b>${sm.pokestore_count||0}</b></div>"
"</div></div>"
"<div class='card'><b>LINKED TRAINERS</b>${ts.map(t=>`<div class='row' style='justify-content:space-between;padding:6px 0;border-bottom:1px solid #2a2238'><span><b>${t.trainer_name}</b> <span class='muted'>[${t.game_id}]</span></span><span class='muted'>Badges ${t.badge_count}/16 · E4 ${t.e4_clears||0}x · Dex ${t.pokedex_caught||0}</span></div>`).join('')||'<div class=muted>No saves linked yet.</div>'}</div>`;"
"}"
"}"
"}"
"async function doAuth(mode){"
"const u=document.getElementById('au').value.trim(),p=document.getElementById('ap').value,rm=document.getElementById('ar').checked;"
"const r=await api('online/hub?path=/api/v1/auth/'+mode,{method:'POST',body:JSON.stringify({username:u,password:p,remember_me:rm,player_id:S.player_id})});"
"if(r.ok&&r.token){AT=r.token;AP=r.profile;AR=rm;localStorage.setItem('pf_remember',rm?'1':'0');if(rm)localStorage.setItem('pf_token',AT);else localStorage.removeItem('pf_token');N('Signed in as @'+r.account.username+'!');render();}else{N(r.error||'Auth failed');}"
"}"
"async function doLogout(){if(AT)await api('online/hub?path=/api/v1/auth/logout',{method:'POST',body:JSON.stringify({token:AT})});AT='';AP=null;localStorage.removeItem('pf_token');N('Signed out.');render();}"
"async function doDiscord(link){"
"const r=await api('online/hub?path=/api/v1/auth/discord/init',{method:'POST',body:JSON.stringify({remember_me:AR,player_id:S.player_id,link_token:link?AT:''})});"
"if(!r.configured||!r.ok){N(r.error||'Discord OAuth2 not configured on Hub server yet.');return;}"
"window.open(r.auth_url,'_blank');N('Complete Discord sign-in in your browser...');if(dcTimer)clearInterval(dcTimer);let n=0;"
"dcTimer=setInterval(async()=>{n++;if(n>60){clearInterval(dcTimer);return;}const pr=await api('online/hub?path=/api/v1/auth/discord/poll?state='+encodeURIComponent(r.state));if(pr.status==='DONE'&&pr.ok){clearInterval(dcTimer);AT=pr.token;AP=pr.profile;if(AR)localStorage.setItem('pf_token',AT);N('Discord sign-in complete!');render();}else if(pr.status==='ERROR'){clearInterval(dcTimer);N(pr.error||'Discord sign-in failed.');}},2000);"
"}"
"async function genMon(){"
"const r=await api(`online/generate?species=${gsp.value}&level=${glv.value}&nature=${gnat.value}&ev=${gev.value}&shiny=${gsh.checked?1:0}&iv31=${giv.checked?1:0}`,{method:'POST'});"
"N(r.message||'Done');syncState();"
"}"
"async function challenge(pid){await api('online/hub?path=/api/v1/battle/challenge',{method:'POST',body:JSON.stringify({challenger_id:S.player_id,opponent_id:pid,game_id:S.game_id,format:'SINGLES',level_rule:'LV50'})});N('Battle challenge sent!');}"
"async function claimGts(id){N('GTS trade request sent for #'+id);}"
"async function wonder(b,s,p){const r=await api(`online/pc/take?box=${b}&slot=${s}&pid=${p}`,{method:'POST'});N(r.ok?'Deposited into Wonder Trade!':'Could not take slot.');render();}"
"render();setInterval(syncState,4000);"
"</script></body></html>";

/* ---- HTTP Query Helpers & Dispatcher ------------------------------------------------------------------------ */

static bool qparam(const char *query, const char *key, char *out, size_t out_sz) {
  if (!query || !key) return false;
  size_t klen = strlen(key);
  const char *p = query;
  while (*p) {
    if (strncmp(p, key, klen) == 0 && p[klen] == '=') {
      p += klen + 1;
      size_t i = 0;
      while (*p && *p != '&' && i + 1 < out_sz) out[i++] = *p++;
      out[i] = 0;
      return true;
    }
    const char *amp = strchr(p, '&');
    if (!amp) break;
    p = amp + 1;
  }
  return false;
}

static unsigned char *dup_str(const char *s, size_t *out_len) {
  size_t n = strlen(s);
  unsigned char *b = (unsigned char *)malloc(n + 1);
  if (!b) return NULL;
  memcpy(b, s, n + 1);
  *out_len = n;
  return b;
}

static bool wait_pending_cmd(void) {
  for (int i = 0; i < 40; i++) {
    SDL_LockMutex(pf_lock());
    bool done = g_cmd.done;
    SDL_UnlockMutex(pf_lock());
    if (done) return true;
    SDL_Delay(25);
  }
  return false;
}

bool pf_online_handle_http(
    const char *method,
    const char *path,
    const char *query,
    const char *req_body,
    size_t req_body_len,
    int *out_status,
    const char **out_ctype,
    unsigned char **out_body,
    size_t *out_len) {
  if (!path || strncmp(path, "/online", 7) != 0) return false;
  *out_status = 200;
  *out_ctype = "application/json";
  *out_body = NULL;
  *out_len = 0;

  if (strcmp(path, "/online") == 0 || strcmp(path, "/online/") == 0) {
    *out_ctype = "text/html; charset=utf-8";
    *out_body = dup_str(PF_ONLINE_HTML, out_len);
    return true;
  }

  if (strcmp(path, "/online/state") == 0) {
    char buf[512];
    SDL_LockMutex(pf_lock());
    snprintf(buf, sizeof buf,
             "{\"game_id\":\"%s\",\"player_id\":\"%s\",\"trainer_name\":\"%s\","
             "\"money\":%u,\"badges\":%d,\"e4_clears\":%d,\"e4_moves\":%d,"
             "\"pc_count\":%d,\"pfb1\":%s,\"pfb1_state\":%u}",
             g_game_id, g_player_id, g_trainer_name, g_money, g_badges,
             g_e4_clears, g_e4_moves, g_pc_count,
             g_pfb1_present ? "true" : "false", g_pfb1_state);
    SDL_UnlockMutex(pf_lock());
    *out_body = dup_str(buf, out_len);
    return true;
  }

  if (strcmp(path, "/online/pc") == 0) {
    SDL_LockMutex(pf_lock());
    size_t cap = (size_t)g_pc_count * 96u + 64u;
    char *json = (char *)malloc(cap);
    if (json) {
      size_t pos = (size_t)snprintf(json, cap, "{\"slots\":[");
      for (int i = 0; i < g_pc_count && pos + 90u < cap; i++) {
        pos += (size_t)snprintf(json + pos, cap - pos,
                                "%s{\"box\":%d,\"slot\":%d,\"species\":%u,\"level\":%u,\"shiny\":%u,\"pid\":%u}",
                                i ? "," : "", g_pc_slots[i].box, g_pc_slots[i].slot,
                                g_pc_slots[i].species, g_pc_slots[i].level,
                                g_pc_slots[i].shiny, g_pc_slots[i].pid);
      }
      pos += (size_t)snprintf(json + pos, cap - pos, "]}");
      *out_body = (unsigned char *)json;
      *out_len = pos;
    }
    SDL_UnlockMutex(pf_lock());
    return true;
  }

  if (strcmp(path, "/online/generate") == 0) {
    char v[32];
    int sp = qparam(query, "species", v, sizeof v) ? atoi(v) : 151;
    int lv = qparam(query, "level", v, sizeof v) ? atoi(v) : 50;
    int nat = qparam(query, "nature", v, sizeof v) ? atoi(v) : 3;
    int ev = qparam(query, "ev", v, sizeof v) ? atoi(v) : 0;
    bool sh = qparam(query, "shiny", v, sizeof v) && atoi(v) != 0;
    bool iv31 = !qparam(query, "iv31", v, sizeof v) || atoi(v) != 0;
    int ball = qparam(query, "ball", v, sizeof v) ? atoi(v) : 4;

    SDL_LockMutex(pf_lock());
    bool is_gen5 = (strcmp(g_game_id, "boundless_black2") == 0);
    memset(&g_cmd, 0, sizeof g_cmd);
    g_cmd.kind = PF_CMD_PLACE_PC;
    g_cmd.data_len = PF_PK_SIZE;
    pf_generate_pk(sp, lv, nat, sh, iv31, ev, ball, is_gen5, SDL_GetTicks(), g_cmd.data);
    SDL_UnlockMutex(pf_lock());

    bool fin = wait_pending_cmd();
    char resp[256];
    SDL_LockMutex(pf_lock());
    if (fin && g_cmd.ok) {
      snprintf(resp, sizeof resp,
               "{\"ok\":true,\"box\":%d,\"slot\":%d,\"message\":\"Generated #%d Lv.%d into PC Box %d Slot %d! Save in-game.\"}",
               g_cmd.out_box, g_cmd.out_slot, sp, lv, g_cmd.out_box + 1, g_cmd.out_slot + 1);
    } else {
      snprintf(resp, sizeof resp, "{\"ok\":false,\"message\":\"Load a DS game save first (or PC boxes full).\"}");
    }
    g_cmd.kind = PF_CMD_NONE;
    SDL_UnlockMutex(pf_lock());
    *out_body = dup_str(resp, out_len);
    return true;
  }

  if (strcmp(path, "/online/pc/take") == 0) {
    char v[32];
    int b = qparam(query, "box", v, sizeof v) ? atoi(v) : 0;
    int s = qparam(query, "slot", v, sizeof v) ? atoi(v) : 0;
    uint32_t pid = qparam(query, "pid", v, sizeof v) ? (uint32_t)strtoul(v, NULL, 10) : 0u;
    SDL_LockMutex(pf_lock());
    memset(&g_cmd, 0, sizeof g_cmd);
    g_cmd.kind = PF_CMD_TAKE_PC;
    g_cmd.box = b;
    g_cmd.slot = s;
    g_cmd.pid = pid;
    SDL_UnlockMutex(pf_lock());
    bool fin = wait_pending_cmd();
    char resp[512];
    SDL_LockMutex(pf_lock());
    if (fin && g_cmd.ok) {
      char hex[PF_PK_SIZE * 2 + 1];
      to_hex(g_cmd.out_pk, PF_PK_SIZE, hex);
      snprintf(resp, sizeof resp, "{\"ok\":true,\"pk_hex\":\"%s\"}", hex);
    } else {
      snprintf(resp, sizeof resp, "{\"ok\":false}");
    }
    g_cmd.kind = PF_CMD_NONE;
    SDL_UnlockMutex(pf_lock());
    *out_body = dup_str(resp, out_len);
    return true;
  }

  if (strcmp(path, "/online/pc/place") == 0 && req_body && req_body_len >= PF_PK_SIZE * 2) {
    uint8_t pk[PF_PK_SIZE];
    if (from_hex(req_body, pk, PF_PK_SIZE) == PF_PK_SIZE) {
      SDL_LockMutex(pf_lock());
      memset(&g_cmd, 0, sizeof g_cmd);
      g_cmd.kind = PF_CMD_PLACE_PC;
      g_cmd.data_len = PF_PK_SIZE;
      memcpy(g_cmd.data, pk, PF_PK_SIZE);
      SDL_UnlockMutex(pf_lock());
      bool fin = wait_pending_cmd();
      char resp[160];
      SDL_LockMutex(pf_lock());
      snprintf(resp, sizeof resp, "{\"ok\":%s,\"box\":%d,\"slot\":%d}",
               (fin && g_cmd.ok) ? "true" : "false", g_cmd.out_box, g_cmd.out_slot);
      g_cmd.kind = PF_CMD_NONE;
      SDL_UnlockMutex(pf_lock());
      *out_body = dup_str(resp, out_len);
      return true;
    }
  }

  if (strcmp(path, "/online/rom-sprite") == 0) {
    char av[32] = "GOLD";
    qparam(query, "id", av, sizeof av);
    char rom_copy[1024];
    SDL_LockMutex(pf_lock());
    snprintf(rom_copy, sizeof rom_copy, "%s", g_rom_path);
    SDL_UnlockMutex(pf_lock());
    unsigned char *bmp = extract_hgss_trainer_bmp(rom_copy, av, out_len);
    if (bmp) {
      *out_ctype = "image/bmp";
      *out_body = bmp;
    } else {
      *out_status = 404;
      *out_ctype = "text/plain";
      *out_body = dup_str("Load a DS ROM first\n", out_len);
    }
    return true;
  }

  if (strcmp(path, "/online/hub") == 0) {
    char api_path[512] = "/api/v1/lobby?game=all";
    qparam(query, "path", api_path, sizeof api_path);
    if (strncmp(api_path, "/api/v1/", 8) != 0) {
      *out_status = 400;
      *out_body = dup_str("{\"error\":\"invalid hub path\"}", out_len);
      return true;
    }
    unsigned char *hub_resp = pf_hub_http(method, api_path, req_body, req_body_len, out_status, out_len);
    if (hub_resp) {
      *out_body = hub_resp;
    } else {
      *out_status = 502;
      *out_body = dup_str("{\"error\":\"hub unreachable\"}", out_len);
    }
    return true;
  }

  *out_status = 404;
  *out_body = dup_str("{\"error\":\"not found\"}", out_len);
  return true;
}
