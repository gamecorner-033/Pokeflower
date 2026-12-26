/* Gen1Recomp (Gen 1-3) integration and Mod Manager backend for PokeFlower Desktop.
 *
 * Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC
 * (https://github.com/bryanthaboi/gen1recomp)
 */
#include "recomp.h"

#include "pd_fs.h"
#include "pd_sha1.h"
#include "rom_zip.h"

#include <SDL.h>
#include <ctype.h>
#include <dirent.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <time.h>

#ifdef _WIN32
#include <direct.h>
#include <windows.h>
#else
#include <sys/wait.h>
#include <unistd.h>
#endif

#if defined(__GNUC__) || defined(__clang__)
#pragma GCC diagnostic ignored "-Wformat-truncation"
#endif

/* ---- Supported vanilla US English Gen 1-3 games (exact 18 SHA-1 hashes + byte lengths) ---- */

static const struct recomp_game_info RECOMP_GAMES[] = {
  /* Gen 1 (1 MiB = 1048576 B) */
  {"red",       "Pokemon Red",       "1.0", 1, "gen1",    1048576L,  "ea9bcae617fdf159b045185467ae58b2e4a48b9a"},
  {"blue",      "Pokemon Blue",      "1.0", 1, "gen1",    1048576L,  "d7037c83e1ae5b39bde3c30787637ba1d4c48ce2"},
  {"yellow",    "Pokemon Yellow",    "1.0", 1, "gen1",    1048576L,  "cc7d03262ebfaf2f06772c1a480c7d9d5f4a38e1"},
  /* Gen 2 (2 MiB = 2097152 B) */
  {"gold",      "Pokemon Gold",      "1.0", 2, "gs",      2097152L,  "d8b8a3600a465308c9953dfa04f0081c05bdcb94"},
  {"silver",    "Pokemon Silver",    "1.0", 2, "gs",      2097152L,  "49b163f7e57702bc939d642a18f591de55d92dae"},
  {"crystal",   "Pokemon Crystal",   "1.0", 2, "crystal", 2097152L,  "f4cd194bdee0d04ca4eac29e09b8e4e9d818c133"},
  {"crystal",   "Pokemon Crystal",   "1.1", 2, "crystal", 2097152L,  "f2f52230b536214ef7c9924f483392993e226cfb"},
  /* Gen 3 (16 MiB = 16777216 B) */
  {"firered",   "Pokemon FireRed",   "1.0", 3, "frlg",    16777216L, "41cb23d8dccc8ebd7c649cd8fbb58eeace6e2fdc"},
  {"firered",   "Pokemon FireRed",   "1.1", 3, "frlg",    16777216L, "dd5945db9b930750cb39d00c84da8571feebf417"},
  {"leafgreen", "Pokemon LeafGreen", "1.0", 3, "frlg",    16777216L, "574fa542ffebb14be69902d1d36f1ec0a4afd71e"},
  {"leafgreen", "Pokemon LeafGreen", "1.1", 3, "frlg",    16777216L, "7862c67bdecbe21d1d69ce082ce34327e1c6ed5e"},
  {"ruby",      "Pokemon Ruby",      "1.0", 3, "rse",     16777216L, "f28b6ffc97847e94a6c21a63cacf633ee5c8df1e"},
  {"ruby",      "Pokemon Ruby",      "1.1", 3, "rse",     16777216L, "610b96a9c9a7d03d2bafb655e7560ccff1a6d894"},
  {"ruby",      "Pokemon Ruby",      "1.2", 3, "rse",     16777216L, "5b64eacf892920518db4ec664e62a086dd5f5bc8"},
  {"sapphire",  "Pokemon Sapphire",  "1.0", 3, "rse",     16777216L, "3ccbbd45f8553c36463f13b938e833f652b793e4"},
  {"sapphire",  "Pokemon Sapphire",  "1.1", 3, "rse",     16777216L, "4722efb8cd45772ca32555b98fd3b9719f8e60a9"},
  {"sapphire",  "Pokemon Sapphire",  "1.2", 3, "rse",     16777216L, "89b45fb172e6b55d51fc0e61989775187f6fe63c"},
  {"emerald",   "Pokemon Emerald",   "1.0", 3, "rse",     16777216L, "f3ae088181bf583e55daf962a92bb46f4f1d07b7"},
};

static const char *const RECOMP_GAME_IDS[RECOMP_GAME_COUNT] = {
  "red", "blue", "yellow", "gold", "silver", "crystal", "firered", "leafgreen", "ruby", "sapphire", "emerald"
};

static const char *const RECOMP_GAME_LABELS[RECOMP_GAME_COUNT] = {
  "Pokemon Red", "Pokemon Blue", "Pokemon Yellow",
  "Pokemon Gold", "Pokemon Silver", "Pokemon Crystal",
  "Pokemon FireRed", "Pokemon LeafGreen",
  "Pokemon Ruby", "Pokemon Sapphire", "Pokemon Emerald"
};

/* ---- Module state & caches ---- */

static char g_data_dir[PATH_MAX];
static char g_saves_dir[PATH_MAX];
static recomp_engine_mode_t g_global_mode = RECOMP_MODE_AUTO;
static void (*g_mode_cb)(recomp_engine_mode_t mode);

/* Cached installed check (1-second TTL to keep UI rendering fast) */
static int g_installed_cache = -1;
static Uint32 g_installed_checked_at;

/* Cached ROM SHA-1 / identification results keyed by path + size + mtime */
#define RECOMP_ROM_CACHE_CAP 256
struct recomp_rom_cache_entry {
  char path[PATH_MAX];
  long size;
  long long mtime;
  const struct recomp_game_info *match;
  bool used;
};
static struct recomp_rom_cache_entry g_rom_cache[RECOMP_ROM_CACHE_CAP];
static int g_rom_cache_next;

/* Cached per-ROM engine overrides from <savesDir>/pokedaisy/recomp-engines.txt */
#define RECOMP_OVERRIDE_CAP 256
struct recomp_override_entry {
  char rom_file[256];
  int mode;
};
static struct {
  char path[PATH_MAX + 64];
  long long mtime;
  long size;
  bool loaded;
  struct recomp_override_entry items[RECOMP_OVERRIDE_CAP];
  int count;
} g_overrides;

/* ---- Small filesystem helpers ---- */

static bool file_exists(const char *path) {
  struct stat st;
  return path && *path && stat(path, &st) == 0 && S_ISREG(st.st_mode);
}

static bool dir_exists(const char *path) {
  struct stat st;
  return path && *path && stat(path, &st) == 0 && S_ISDIR(st.st_mode);
}

static bool mkdir_p(const char *path) {
  if (!path || !*path)
    return false;
  if (dir_exists(path))
    return true;
  char buf[PATH_MAX];
  snprintf(buf, sizeof buf, "%s", path);
  size_t len = strlen(buf);
  while (len > 1 && (buf[len - 1] == '/' || buf[len - 1] == '\\'))
    buf[--len] = 0;
  for (char *p = buf + 1; *p; p++) {
    if (*p == '/' || *p == '\\') {
      if (p - buf == 2 && buf[1] == ':')
        continue;
      char saved = *p;
      *p = 0;
      if (!dir_exists(buf))
        pd_mkdir(buf);
      *p = saved;
    }
  }
  if (!dir_exists(buf))
    return pd_mkdir(buf) == 0 || dir_exists(buf);
  return true;
}

static bool copy_file_raw(const char *src, const char *dst) {
  FILE *in = fopen(src, "rb");
  if (!in)
    return false;
  FILE *out = fopen(dst, "wb");
  if (!out) {
    fclose(in);
    return false;
  }
  char buf[32768];
  bool ok = true;
  for (size_t n; ok && (n = fread(buf, 1, sizeof buf, in)) > 0;)
    ok = fwrite(buf, 1, n, out) == n;
  ok = ok && !ferror(in);
  fclose(in);
  if (fflush(out) != 0)
    ok = false;
  if (fsync(fileno(out)) != 0) {
    /* ignore fsync errors on filesystems that don't support it */
  }
  if (fclose(out) != 0)
    ok = false;
  if (!ok)
    remove(dst);
  return ok;
}

static bool remove_tree(const char *path, int depth) {
  if (!path || !*path || depth > 16)
    return false;
  struct stat st;
  if (stat(path, &st) != 0)
    return true;
  if (!S_ISDIR(st.st_mode))
    return remove(path) == 0;
  DIR *d = opendir(path);
  if (!d)
    return false;
  bool ok = true;
  struct dirent *e;
  while ((e = readdir(d)) != NULL) {
    if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, ".."))
      continue;
    char child[PATH_MAX];
    if ((size_t)snprintf(child, sizeof child, "%s/%s", path, e->d_name) >= sizeof child) {
      ok = false;
      continue;
    }
    if (!remove_tree(child, depth + 1))
      ok = false;
  }
  closedir(d);
#ifdef _WIN32
  if (_rmdir(path) != 0)
    ok = false;
#else
  if (rmdir(path) != 0)
    ok = false;
#endif
  return ok;
}

static bool copy_tree_skip_baseroms(const char *src, const char *dst, bool skip_baseroms, int depth) {
  if (depth > 16)
    return false;
  if (!mkdir_p(dst))
    return false;
  DIR *d = opendir(src);
  if (!d)
    return false;
  bool ok = true;
  struct dirent *e;
  while ((e = readdir(d)) != NULL) {
    if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, ".."))
      continue;
    if (depth == 0 && skip_baseroms && !strcasecmp(e->d_name, "baseroms"))
      continue;
    char s[PATH_MAX], t[PATH_MAX];
    if ((size_t)snprintf(s, sizeof s, "%s/%s", src, e->d_name) >= sizeof s ||
        (size_t)snprintf(t, sizeof t, "%s/%s", dst, e->d_name) >= sizeof t) {
      ok = false;
      continue;
    }
    struct stat st;
    if (stat(s, &st) != 0) {
      ok = false;
      continue;
    }
    if (S_ISDIR(st.st_mode)) {
      if (!copy_tree_skip_baseroms(s, t, false, depth + 1))
        ok = false;
    } else if (S_ISREG(st.st_mode)) {
      if (!copy_file_raw(s, t))
        ok = false;
    }
  }
  closedir(d);
  return ok;
}

static bool is_valid_mod_id(const char *id) {
  if (!id || !*id || strlen(id) >= 92)
    return false;
  for (const char *p = id; *p; p++) {
    unsigned char ch = (unsigned char)*p;
    if (!(isalnum(ch) || ch == '_' || ch == '-'))
      return false;
  }
  return true;
}

static char *read_text_file(const char *path, size_t *out_len) {
  if (out_len)
    *out_len = 0;
  FILE *f = fopen(path, "rb");
  if (!f)
    return NULL;
  if (fseek(f, 0, SEEK_END) != 0) {
    fclose(f);
    return NULL;
  }
  long sz = ftell(f);
  if (sz < 0 || sz > (8 * 1024 * 1024)) {
    fclose(f);
    return NULL;
  }
  fseek(f, 0, SEEK_SET);
  char *buf = malloc((size_t)sz + 1);
  if (!buf) {
    fclose(f);
    return NULL;
  }
  size_t n = sz > 0 ? fread(buf, 1, (size_t)sz, f) : 0;
  fclose(f);
  buf[n] = 0;
  if (out_len)
    *out_len = n;
  return buf;
}

static void trim_line(char *s) {
  if (!s)
    return;
  size_t n = strlen(s);
  while (n > 0 && (s[n - 1] == '\r' || s[n - 1] == '\n' || s[n - 1] == ' ' || s[n - 1] == '\t'))
    s[--n] = 0;
  char *p = s;
  while (*p == ' ' || *p == '\t')
    p++;
  if (p != s)
    memmove(s, p, strlen(p) + 1);
}

/* ---- Lifecycle & Mode Helpers ---- */

void recomp_init(const char *data_dir, const char *saves_dir) {
  if (data_dir && *data_dir)
    snprintf(g_data_dir, sizeof g_data_dir, "%s", data_dir);
  if (saves_dir && *saves_dir)
    snprintf(g_saves_dir, sizeof g_saves_dir, "%s", saves_dir);
  g_installed_cache = -1;
  g_overrides.loaded = false;
}

const char *recomp_mode_name(recomp_engine_mode_t mode) {
  switch (mode) {
  case RECOMP_MODE_RECOMP:   return "recomp";
  case RECOMP_MODE_EMULATOR: return "emulator";
  case RECOMP_MODE_AUTO:
  default:                   return "auto";
  }
}

const char *recomp_mode_label(recomp_engine_mode_t mode) {
  switch (mode) {
  case RECOMP_MODE_RECOMP:   return "RECOMP";
  case RECOMP_MODE_EMULATOR: return "EMULATOR";
  case RECOMP_MODE_AUTO:
  default:                   return "AUTO";
  }
}

recomp_engine_mode_t recomp_mode_parse(const char *str) {
  if (!str)
    return RECOMP_MODE_AUTO;
  if (!strcasecmp(str, "recomp") || !strcmp(str, "1"))
    return RECOMP_MODE_RECOMP;
  if (!strcasecmp(str, "emulator") || !strcasecmp(str, "emu") || !strcmp(str, "2"))
    return RECOMP_MODE_EMULATOR;
  return RECOMP_MODE_AUTO;
}

recomp_engine_mode_t recomp_get_global_mode(void) {
  return g_global_mode;
}

void recomp_set_global_mode(recomp_engine_mode_t mode) {
  if (mode != RECOMP_MODE_AUTO && mode != RECOMP_MODE_RECOMP && mode != RECOMP_MODE_EMULATOR)
    mode = RECOMP_MODE_AUTO;
  if (g_global_mode != mode) {
    g_global_mode = mode;
    if (g_mode_cb)
      g_mode_cb(mode);
  }
}

void recomp_set_mode_callback(void (*cb)(recomp_engine_mode_t mode)) {
  g_mode_cb = cb;
}

/* ---- Per-ROM override TSV (<savesDir>/pokedaisy/recomp-engines.txt) ---- */

static void overrides_reload_if_needed(const char *saves_dir) {
  const char *sd = (saves_dir && *saves_dir) ? saves_dir : g_saves_dir;
  if (!sd || !*sd) {
    g_overrides.count = 0;
    g_overrides.loaded = true;
    return;
  }
  char path[PATH_MAX + 64];
  snprintf(path, sizeof path, "%s/pokedaisy/recomp-engines.txt", sd);
  struct stat st;
  bool have = stat(path, &st) == 0 && S_ISREG(st.st_mode);
  if (g_overrides.loaded && !strcmp(g_overrides.path, path)) {
    if (!have && g_overrides.size == -1)
      return;
    if (have && (long long)st.st_mtime == g_overrides.mtime && (long)st.st_size == g_overrides.size)
      return;
  }
  snprintf(g_overrides.path, sizeof g_overrides.path, "%s", path);
  g_overrides.count = 0;
  g_overrides.loaded = true;
  if (!have) {
    g_overrides.mtime = 0;
    g_overrides.size = -1;
    return;
  }
  g_overrides.mtime = (long long)st.st_mtime;
  g_overrides.size = (long)st.st_size;
  FILE *f = fopen(path, "r");
  if (!f)
    return;
  char line[512];
  while (fgets(line, sizeof line, f) && g_overrides.count < RECOMP_OVERRIDE_CAP) {
    line[strcspn(line, "\r\n")] = 0;
    char *tab = strchr(line, '\t');
    if (!tab || tab == line || !tab[1])
      continue;
    *tab = 0;
    struct recomp_override_entry *e = &g_overrides.items[g_overrides.count++];
    snprintf(e->rom_file, sizeof e->rom_file, "%s", line);
    e->mode = (int)recomp_mode_parse(tab + 1);
  }
  fclose(f);
}

int recomp_get_rom_override(const char *saves_dir, const char *rom_file) {
  if (!rom_file || !*rom_file)
    return RECOMP_MODE_INHERIT;
  overrides_reload_if_needed(saves_dir);
  for (int i = 0; i < g_overrides.count; i++) {
    if (!strcmp(g_overrides.items[i].rom_file, rom_file))
      return g_overrides.items[i].mode;
  }
  return RECOMP_MODE_INHERIT;
}

bool recomp_set_rom_override(const char *saves_dir, const char *rom_file, int mode) {
  const char *sd = (saves_dir && *saves_dir) ? saves_dir : g_saves_dir;
  if (!sd || !*sd || !rom_file || !*rom_file)
    return false;
  char dir[PATH_MAX + 32], list[PATH_MAX + 64], tmp[PATH_MAX + 72];
  snprintf(dir, sizeof dir, "%s/pokedaisy", sd);
  mkdir_p(dir);
  snprintf(list, sizeof list, "%s/recomp-engines.txt", dir);
  snprintf(tmp, sizeof tmp, "%s.tmp", list);

  FILE *in = fopen(list, "r");
  FILE *out = fopen(tmp, "w");
  if (!out) {
    if (in)
      fclose(in);
    return false;
  }
  char line[512];
  size_t n = strlen(rom_file);
  int kept = 0;
  bool ok = true;
  while (in && fgets(line, sizeof line, in)) {
    line[strcspn(line, "\r\n")] = 0;
    if (!line[0] || (!strncmp(line, rom_file, n) && line[n] == '\t'))
      continue;
    ok = fprintf(out, "%s\n", line) > 0 && ok;
    kept++;
  }
  if (in)
    fclose(in);
  if (mode >= RECOMP_MODE_AUTO && mode <= RECOMP_MODE_EMULATOR) {
    ok = fprintf(out, "%s\t%s\n", rom_file, recomp_mode_name((recomp_engine_mode_t)mode)) > 0 && ok;
    kept++;
  }
  if (fflush(out) != 0)
    ok = false;
  if (fclose(out) != 0)
    ok = false;
  if (!ok) {
    remove(tmp);
    return false;
  }
  bool res;
  if (!kept) {
    remove(tmp);
    remove(list);
    res = true;
  } else {
    res = pd_rename(tmp, list) == 0;
  }
  g_overrides.loaded = false;
  return res;
}

recomp_engine_mode_t recomp_effective_mode(const char *saves_dir, const char *rom_file) {
  int ov = recomp_get_rom_override(saves_dir, rom_file);
  if (ov >= RECOMP_MODE_AUTO && ov <= RECOMP_MODE_EMULATOR)
    return (recomp_engine_mode_t)ov;
  return g_global_mode;
}

bool recomp_should_use(const char *saves_dir, const char *rom_file, bool *needs_install) {
  if (needs_install)
    *needs_install = false;
  recomp_engine_mode_t mode = recomp_effective_mode(saves_dir, rom_file);
  if (mode == RECOMP_MODE_EMULATOR)
    return false;
  bool installed = recomp_is_installed();
  if (mode == RECOMP_MODE_RECOMP) {
    if (!installed && needs_install)
      *needs_install = true;
    return true;
  }
  /* RECOMP_MODE_AUTO: launch Recomp if installed, else fall back cleanly to emulator */
  return installed;
}

/* ---- Vanilla Gen 1-3 SHA-1 Identification + Cache ---- */

const struct recomp_game_info *recomp_match_sha1(const char *sha1_hex, long rom_size) {
  if (!sha1_hex || strlen(sha1_hex) != 40)
    return NULL;
  size_t count = sizeof RECOMP_GAMES / sizeof RECOMP_GAMES[0];
  for (size_t i = 0; i < count; i++) {
    if (rom_size > 0 && RECOMP_GAMES[i].expected_size != rom_size)
      continue;
    if (!strcasecmp(sha1_hex, RECOMP_GAMES[i].sha1))
      return &RECOMP_GAMES[i];
  }
  return NULL;
}

struct sha1_stream_ctx {
  struct pd_sha1 sha;
  long total;
};

static bool sha1_stream_cb(void *user, const void *data, size_t n) {
  struct sha1_stream_ctx *ctx = user;
  if (ctx->total > 32L * 1024L * 1024L)
    return false; /* vanilla Gen 1-3 ROMs are at most 16 MiB */
  pd_sha1_update(&ctx->sha, data, n);
  ctx->total += (long)n;
  return true;
}

static bool has_gen13_ext(const char *path) {
  const char *dot = strrchr(pd_base_name(path), '.');
  if (!dot)
    return false;
  return !strcasecmp(dot, ".gb") || !strcasecmp(dot, ".gbc") || !strcasecmp(dot, ".gba") || !strcasecmp(dot, ".zip");
}

const struct recomp_game_info *recomp_identify_rom(const char *rom_path) {
  if (!rom_path || !*rom_path || !has_gen13_ext(rom_path))
    return NULL;
  struct stat st;
  if (stat(rom_path, &st) != 0 || !S_ISREG(st.st_mode))
    return NULL;
  /* Fast reject for loose ROMs whose size doesn't match 1/2/16 MiB */
  if (!rom_zipped(rom_path) && st.st_size != 1048576L && st.st_size != 2097152L && st.st_size != 16777216L)
    return NULL;

  /* Cache hit check */
  for (int i = 0; i < RECOMP_ROM_CACHE_CAP; i++) {
    if (g_rom_cache[i].used && g_rom_cache[i].size == (long)st.st_size &&
        g_rom_cache[i].mtime == (long long)st.st_mtime && !strcmp(g_rom_cache[i].path, rom_path))
      return g_rom_cache[i].match;
  }

  struct sha1_stream_ctx ctx;
  pd_sha1_init(&ctx.sha);
  ctx.total = 0;
  const struct recomp_game_info *match = NULL;
  if (rom_read(rom_path, sha1_stream_cb, &ctx)) {
    char hex[41];
    pd_sha1_hex(&ctx.sha, hex);
    match = recomp_match_sha1(hex, ctx.total);
  }

  struct recomp_rom_cache_entry *slot = &g_rom_cache[g_rom_cache_next];
  g_rom_cache_next = (g_rom_cache_next + 1) % RECOMP_ROM_CACHE_CAP;
  snprintf(slot->path, sizeof slot->path, "%s", rom_path);
  slot->size = (long)st.st_size;
  slot->mtime = (long long)st.st_mtime;
  slot->match = match;
  slot->used = true;
  return match;
}

const char *recomp_game_id_at(int index) {
  if (index < 0 || index >= RECOMP_GAME_COUNT)
    return NULL;
  return RECOMP_GAME_IDS[index];
}

const char *recomp_game_label(const char *game_id) {
  if (!game_id || !*game_id)
    return "ALL GEN 1-3";
  for (int i = 0; i < RECOMP_GAME_COUNT; i++) {
    if (!strcasecmp(RECOMP_GAME_IDS[i], game_id))
      return RECOMP_GAME_LABELS[i];
  }
  return game_id;
}

/* ---- Managed Runtime Paths, portable.txt & Detection ---- */

static bool read_custom_runtime_path(char *out, size_t size) {
  if (!g_data_dir[0])
    return false;
  char cfg[PATH_MAX + 48];
  snprintf(cfg, sizeof cfg, "%s/recomp/runtime-path.txt", g_data_dir);
  FILE *f = fopen(cfg, "r");
  if (!f)
    return false;
  char line[PATH_MAX];
  bool found = false;
  while (fgets(line, sizeof line, f)) {
    trim_line(line);
    if (line[0] && line[0] != '#') {
      snprintf(out, size, "%s", line);
      found = true;
      break;
    }
  }
  fclose(f);
  return found;
}

bool recomp_runtime_dir(char *out, size_t size) {
  if (!out || size < 16 || !g_data_dir[0])
    return false;
  char custom[PATH_MAX];
  if (read_custom_runtime_path(custom, sizeof custom)) {
    if (dir_exists(custom)) {
      snprintf(out, size, "%s", custom);
      return true;
    }
    if (file_exists(custom)) {
      char *slash = strrchr(custom, '/');
      char *back = strrchr(custom, '\\');
      if (back && (!slash || back > slash))
        slash = back;
      if (slash && slash > custom) {
        *slash = 0;
        snprintf(out, size, "%s", custom);
        return true;
      }
    }
  }
  snprintf(out, size, "%s/recomp", g_data_dir);
  return true;
}

bool recomp_exe_path(char *out, size_t size) {
  if (!out || size < 16)
    return false;
  char custom[PATH_MAX];
  if (read_custom_runtime_path(custom, sizeof custom) && file_exists(custom)) {
    snprintf(out, size, "%s", custom);
    return true;
  }
  char dir[PATH_MAX];
  if (!recomp_runtime_dir(dir, sizeof dir))
    return false;
#ifdef _WIN32
  snprintf(out, size, "%s/gen1recomp.exe", dir);
#else
  snprintf(out, size, "%s/gen1recomp", dir);
  if (!file_exists(out)) {
    char appimg[PATH_MAX + 32];
    snprintf(appimg, sizeof appimg, "%s/gen1recomp.AppImage", dir);
    if (file_exists(appimg))
      snprintf(out, size, "%s", appimg);
  }
#endif
  return true;
}

void recomp_refresh_installed(void) {
  g_installed_cache = -1;
}

bool recomp_is_installed(void) {
  Uint32 now = SDL_GetTicks();
  if (g_installed_cache >= 0 && (now - g_installed_checked_at) < 1000u)
    return g_installed_cache != 0;
  char exe[PATH_MAX];
  bool ok = recomp_exe_path(exe, sizeof exe) && file_exists(exe);
  g_installed_cache = ok ? 1 : 0;
  g_installed_checked_at = now;
  return ok;
}

bool recomp_installed_version(char *out, size_t size) {
  if (!out || !size)
    return false;
  out[0] = 0;
  char dir[PATH_MAX], path[PATH_MAX + 32];
  if (!recomp_runtime_dir(dir, sizeof dir))
    return false;
  snprintf(path, sizeof path, "%s/version.txt", dir);
  FILE *f = fopen(path, "r");
  if (!f)
    return false;
  char line[64];
  bool ok = fgets(line, sizeof line, f) != NULL;
  fclose(f);
  if (!ok)
    return false;
  trim_line(line);
  if (!line[0])
    return false;
  snprintf(out, size, "%s", line);
  return true;
}

bool recomp_ensure_portable(void) {
  char dir[PATH_MAX], portable[PATH_MAX + 32];
  if (!recomp_runtime_dir(dir, sizeof dir))
    return false;
  if (!mkdir_p(dir))
    return false;
  snprintf(portable, sizeof portable, "%s/portable.txt", dir);
  if (file_exists(portable))
    return true;
  FILE *f = fopen(portable, "wb");
  if (!f)
    return false;
  fclose(f);
  return true;
}

/* ---- Windows Process Helpers (zero extra DLLs, UTF-8 safe via CreateProcessW) ---- */

#ifdef _WIN32
static bool utf8_to_wide(const char *src, wchar_t *dst, int cap) {
  if (!src || !dst || cap <= 0)
    return false;
  int n = MultiByteToWideChar(CP_UTF8, 0, src, -1, dst, cap);
  return n > 0 && n <= cap;
}

static void to_win_slashes(char *s) {
  for (; s && *s; s++)
    if (*s == '/')
      *s = '\\';
}

/* Runs a temporary PowerShell script with CREATE_NO_WINDOW and passes up to two literal string arguments. */
static int run_ps1_script(const char *script_body, const char *arg1, const char *arg2, const char *work_dir,
                          char *err, size_t err_cap) {
  if (!mkdir_p(work_dir)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Cannot create directory %s", work_dir);
    return -1;
  }
  char ps1[PATH_MAX + 32], logp[PATH_MAX + 32];
  snprintf(ps1, sizeof ps1, "%s/.g1r_helper.ps1", work_dir);
  snprintf(logp, sizeof logp, "%s/.g1r_helper.log", work_dir);
  remove(logp);

  FILE *f = fopen(ps1, "wb");
  if (!f) {
    if (err && err_cap)
      snprintf(err, err_cap, "Cannot write helper script");
    return -1;
  }
  /* UTF-8 BOM so Windows PowerShell 5.1 always reads UTF-8 cleanly */
  static const unsigned char bom[3] = {0xEF, 0xBB, 0xBF};
  fwrite(bom, 1, 3, f);
  fputs(script_body, f);
  fclose(f);

  char ps1w_utf8[PATH_MAX + 32], a1[PATH_MAX + 32], a2[PATH_MAX + 32], lg[PATH_MAX + 32];
  snprintf(ps1w_utf8, sizeof ps1w_utf8, "%s", ps1);
  snprintf(a1, sizeof a1, "%s", arg1 ? arg1 : "");
  snprintf(a2, sizeof a2, "%s", arg2 ? arg2 : "");
  snprintf(lg, sizeof lg, "%s", logp);
  to_win_slashes(ps1w_utf8);
  to_win_slashes(a1);
  to_win_slashes(a2);
  to_win_slashes(lg);

  char cmd_utf8[PATH_MAX * 4 + 256];
  snprintf(cmd_utf8, sizeof cmd_utf8,
           "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File \"%s\" \"%s\" \"%s\" \"%s\"",
           ps1w_utf8, a1, a2, lg);

  wchar_t wcmd[PATH_MAX * 4 + 256];
  if (!utf8_to_wide(cmd_utf8, wcmd, (int)(sizeof wcmd / sizeof wcmd[0]))) {
    remove(ps1);
    if (err && err_cap)
      snprintf(err, err_cap, "Command path too long");
    return -1;
  }

  STARTUPINFOW si;
  PROCESS_INFORMATION pi;
  memset(&si, 0, sizeof si);
  memset(&pi, 0, sizeof pi);
  si.cb = sizeof si;
  si.dwFlags = STARTF_USESHOWWINDOW;
  si.wShowWindow = SW_HIDE;

  if (!CreateProcessW(NULL, wcmd, NULL, NULL, FALSE, CREATE_NO_WINDOW, NULL, NULL, &si, &pi)) {
    remove(ps1);
    if (err && err_cap)
      snprintf(err, err_cap, "Failed to start PowerShell (err %lu)", (unsigned long)GetLastError());
    return -1;
  }

  WaitForSingleObject(pi.hProcess, INFINITE);
  DWORD exit_code = 1;
  GetExitCodeProcess(pi.hProcess, &exit_code);
  CloseHandle(pi.hThread);
  CloseHandle(pi.hProcess);
  remove(ps1);

  if (exit_code != 0 && err && err_cap) {
    char *log_txt = read_text_file(logp, NULL);
    if (log_txt && log_txt[0]) {
      trim_line(log_txt);
      /* Take last non-empty line or first 160 chars */
      char *last = strrchr(log_txt, '\n');
      const char *msg = (last && last[1]) ? last + 1 : log_txt;
      snprintf(err, err_cap, "%s", msg);
      trim_line(err);
    } else {
      snprintf(err, err_cap, "PowerShell operation failed (exit %lu)", (unsigned long)exit_code);
    }
    free(log_txt);
  }
  remove(logp);
  return (int)exit_code;
}
#endif

/* ---- One-Click Official Gen1Recomp Runtime Installer ---- */

bool recomp_install_runtime(char *err, size_t err_cap) {
  if (err && err_cap)
    err[0] = 0;
  char dir[PATH_MAX];
  if (!recomp_runtime_dir(dir, sizeof dir)) {
    if (err && err_cap)
      snprintf(err, err_cap, "DATA directory not initialized");
    return false;
  }
  if (!mkdir_p(dir)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Cannot create DATA/recomp folder");
    return false;
  }

#ifdef _WIN32
  static const char INSTALL_PS1[] =
    "param([string]$OutDir, [string]$Unused, [string]$LogFile)\n"
    "$ErrorActionPreference = 'Stop'\n"
    "try {\n"
    "  [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12\n"
    "  $headers = @{ 'User-Agent' = 'PokeFlower-Desktop'; 'Accept' = 'application/vnd.github+json' }\n"
    "  $rel = Invoke-RestMethod -Uri 'https://api.github.com/repos/bryanthaboi/gen1recomp/releases/latest' -Headers $headers -TimeoutSec 25\n"
    "  $asset = $rel.assets | Where-Object { $_.name -like 'gen1recomp-*-windows.zip' } | Select-Object -First 1\n"
    "  if (-not $asset) { $asset = $rel.assets | Where-Object { $_.name -like '*windows*.zip' } | Select-Object -First 1 }\n"
    "  if (-not $asset) { throw 'No Windows release zip found in latest Gen1Recomp release.' }\n"
    "  $zipPath = Join-Path $OutDir '.download.zip'\n"
    "  $stageDir = Join-Path $OutDir '.staging'\n"
    "  if (Test-Path -LiteralPath $zipPath) { Remove-Item -LiteralPath $zipPath -Force }\n"
    "  if (Test-Path -LiteralPath $stageDir) { Remove-Item -LiteralPath $stageDir -Recurse -Force }\n"
    "  $curlExe = Join-Path $env:SystemRoot 'System32\\curl.exe'\n"
    "  if (Test-Path -LiteralPath $curlExe) {\n"
    "    & $curlExe -fsSL --retry 2 --connect-timeout 15 -A 'PokeFlower-Desktop' -o $zipPath $asset.browser_download_url\n"
    "    if ($LASTEXITCODE -ne 0) { throw 'Download failed (curl).' }\n"
    "  } else {\n"
    "    Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $zipPath -Headers $headers -UseBasicParsing\n"
    "  }\n"
    "  Expand-Archive -LiteralPath $zipPath -DestinationPath $stageDir -Force\n"
    "  $exe = Get-ChildItem -LiteralPath $stageDir -Filter 'gen1recomp.exe' -Recurse -File | Select-Object -First 1\n"
    "  if (-not $exe) { throw 'gen1recomp.exe not found inside downloaded archive.' }\n"
    "  $srcRoot = $exe.Directory.FullName\n"
    "  $preserve = @('saves', 'mods', 'options.lua', 'options.lua.bak', 'portable.txt', 'runtime-path.txt', 'version.txt')\n"
    "  Get-ChildItem -LiteralPath $srcRoot -Force | ForEach-Object {\n"
    "    if ($preserve -contains $_.Name.ToLower()) { return }\n"
    "    $dst = Join-Path $OutDir $_.Name\n"
    "    if ($_.PSIsContainer) {\n"
    "      Copy-Item -LiteralPath $_.FullName -Destination $dst -Recurse -Force\n"
    "    } else {\n"
    "      Copy-Item -LiteralPath $_.FullName -Destination $dst -Force\n"
    "    }\n"
    "  }\n"
    "  $portPath = Join-Path $OutDir 'portable.txt'\n"
    "  if (-not (Test-Path -LiteralPath $portPath)) { [System.IO.File]::WriteAllText($portPath, '') }\n"
    "  $verTag = if ($rel.tag_name) { [string]$rel.tag_name } else { 'latest' }\n"
    "  [System.IO.File]::WriteAllText((Join-Path $OutDir 'version.txt'), $verTag)\n"
    "  Remove-Item -LiteralPath $zipPath -Force -ErrorAction SilentlyContinue\n"
    "  Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue\n"
    "  exit 0\n"
    "} catch {\n"
    "  $msg = $_.Exception.Message\n"
    "  if ($LogFile) { [System.IO.File]::WriteAllText($LogFile, $msg) }\n"
    "  exit 1\n"
    "}\n";

  int rc = run_ps1_script(INSTALL_PS1, dir, "", dir, err, err_cap);
  recomp_ensure_portable();
  recomp_refresh_installed();
  if (rc != 0 || !recomp_is_installed()) {
    if (err && err_cap && !err[0])
      snprintf(err, err_cap, "Gen1Recomp install failed");
    return false;
  }
  return true;
#else
  if (err && err_cap)
    snprintf(err, err_cap, "Download Gen1Recomp into %s/recomp", g_data_dir);
  return false;
#endif
}

/* ---- Direct Launch (gen1recomp.exe --game=<id> --rom=<abs_path>) ---- */

int recomp_launch_game(const char *rom_path, const char *game_id, char *err, size_t err_cap) {
  if (err && err_cap)
    err[0] = 0;
  if (!rom_path || !*rom_path || !game_id || !*game_id) {
    if (err && err_cap)
      snprintf(err, err_cap, "Invalid ROM or game id");
    return -1;
  }

  char exe[PATH_MAX], rdir[PATH_MAX];
  if (!recomp_runtime_dir(rdir, sizeof rdir) || !recomp_exe_path(exe, sizeof exe) || !file_exists(exe)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Gen1Recomp runtime is not installed");
    return -1;
  }

  /* Unpack .zip if called directly with a zipped ROM */
  char unpacked[PATH_MAX];
  const char *actual_rom = rom_path;
  if (rom_zipped(rom_path)) {
    if (!rom_unzip(rom_path, g_data_dir, g_saves_dir[0] ? g_saves_dir : NULL, NULL, unpacked, sizeof unpacked)) {
      if (err && err_cap)
        snprintf(err, err_cap, "Cannot unpack zipped ROM");
      return -1;
    }
    actual_rom = unpacked;
  }

  recomp_ensure_portable();

#ifdef _WIN32
  char abs_rom[PATH_MAX], abs_exe[PATH_MAX], abs_dir[PATH_MAX];
  if (!_fullpath(abs_rom, actual_rom, sizeof abs_rom))
    snprintf(abs_rom, sizeof abs_rom, "%s", actual_rom);
  if (!_fullpath(abs_exe, exe, sizeof abs_exe))
    snprintf(abs_exe, sizeof abs_exe, "%s", exe);
  if (!_fullpath(abs_dir, rdir, sizeof abs_dir))
    snprintf(abs_dir, sizeof abs_dir, "%s", rdir);
  to_win_slashes(abs_rom);
  to_win_slashes(abs_exe);
  to_win_slashes(abs_dir);

  /* MUST use --flag=value syntax per Gen1Recomp LaunchOptions.lua */
  char cmd_utf8[PATH_MAX * 3 + 128];
  snprintf(cmd_utf8, sizeof cmd_utf8, "\"%s\" \"--game=%s\" \"--rom=%s\"", abs_exe, game_id, abs_rom);

  wchar_t wexe[PATH_MAX], wdir[PATH_MAX], wcmd[PATH_MAX * 3 + 128];
  if (!utf8_to_wide(abs_exe, wexe, PATH_MAX) || !utf8_to_wide(abs_dir, wdir, PATH_MAX) ||
      !utf8_to_wide(cmd_utf8, wcmd, (int)(sizeof wcmd / sizeof wcmd[0]))) {
    if (err && err_cap)
      snprintf(err, err_cap, "Path conversion failed");
    return -1;
  }

  STARTUPINFOW si;
  PROCESS_INFORMATION pi;
  memset(&si, 0, sizeof si);
  memset(&pi, 0, sizeof pi);
  si.cb = sizeof si;

  fprintf(stderr, "Gen1Recomp launch: %s\n", cmd_utf8);
  if (!CreateProcessW(wexe, wcmd, NULL, NULL, FALSE, 0, NULL, wdir, &si, &pi)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Failed to launch Gen1Recomp (err %lu)", (unsigned long)GetLastError());
    return -1;
  }

  /* Keep SDL responsive while Gen1Recomp runs */
  while (WaitForSingleObject(pi.hProcess, 50) == WAIT_TIMEOUT) {
    SDL_PumpEvents();
  }
  DWORD code = 0;
  GetExitCodeProcess(pi.hProcess, &code);
  CloseHandle(pi.hThread);
  CloseHandle(pi.hProcess);
  return (int)code;
#else
  char abs_rom[PATH_MAX];
  if (!realpath(actual_rom, abs_rom))
    snprintf(abs_rom, sizeof abs_rom, "%s", actual_rom);

  char arg_game[64], arg_rom[PATH_MAX + 16];
  snprintf(arg_game, sizeof arg_game, "--game=%s", game_id);
  snprintf(arg_rom, sizeof arg_rom, "--rom=%s", abs_rom);

  pid_t pid = fork();
  if (pid < 0) {
    if (err && err_cap)
      snprintf(err, err_cap, "fork failed");
    return -1;
  }
  if (pid == 0) {
    if (chdir(rdir) != 0)
      _exit(127);
    char *argv[] = {exe, arg_game, arg_rom, NULL};
    execv(exe, argv);
    _exit(127);
  }
  int status = 0;
  while (waitpid(pid, &status, WNOHANG) == 0) {
    SDL_PumpEvents();
    SDL_Delay(50);
  }
  if (WIFEXITED(status))
    return WEXITSTATUS(status);
  return -1;
#endif
}

/* ---- Minimal JSON helpers for mods/<id>/manifest.json ---- */

static const char *json_skip_ws(const char *p) {
  while (p && (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n'))
    p++;
  return p;
}

/* Parses a JSON string starting at opening '"', writes unescaped UTF-8 to out, returns pointer past closing '"'. */
static const char *json_parse_string(const char *p, char *out, size_t cap) {
  if (!p || *p != '"')
    return NULL;
  p++;
  size_t n = 0;
  while (*p && *p != '"') {
    char ch = *p++;
    if (ch == '\\' && *p) {
      char esc = *p++;
      switch (esc) {
      case '"':  ch = '"'; break;
      case '\\': ch = '\\'; break;
      case '/':  ch = '/'; break;
      case 'n':  ch = '\n'; break;
      case 'r':  ch = '\r'; break;
      case 't':  ch = '\t'; break;
      case 'u':
        /* Skip 4 hex digits; emit '?' for non-ASCII escapes */
        if (isxdigit((unsigned char)p[0]) && isxdigit((unsigned char)p[1]) &&
            isxdigit((unsigned char)p[2]) && isxdigit((unsigned char)p[3])) {
          unsigned cp = 0;
          for (int k = 0; k < 4; k++) {
            char h = p[k];
            cp = (cp << 4) | (unsigned)(h >= '0' && h <= '9' ? h - '0' : (tolower((unsigned char)h) - 'a' + 10));
          }
          p += 4;
          ch = (cp < 0x80) ? (char)cp : '?';
        }
        break;
      default:   ch = esc; break;
      }
    }
    if (out && n + 1 < cap)
      out[n++] = ch;
  }
  if (out && cap > 0)
    out[n] = 0;
  return *p == '"' ? p + 1 : NULL;
}

static const char *json_skip_value(const char *p) {
  p = json_skip_ws(p);
  if (!p || !*p)
    return p;
  if (*p == '"')
    return json_parse_string(p, NULL, 0);
  if (*p == '{' || *p == '[') {
    char open = *p, close = (open == '{') ? '}' : ']';
    int depth = 1;
    p++;
    while (*p && depth > 0) {
      if (*p == '"') {
        const char *q = json_parse_string(p, NULL, 0);
        if (!q)
          return p;
        p = q;
        continue;
      }
      if (*p == open)
        depth++;
      else if (*p == close)
        depth--;
      p++;
    }
    return p;
  }
  while (*p && *p != ',' && *p != '}' && *p != ']' && *p != ' ' && *p != '\t' && *p != '\r' && *p != '\n')
    p++;
  return p;
}

static bool parse_manifest_json(const char *json, struct recomp_mod *m) {
  const char *p = json_skip_ws(json);
  if (!p || *p != '{')
    return false;
  p++;
  m->priority = 100;
  while (*p) {
    p = json_skip_ws(p);
    if (*p == '}' || !*p)
      break;
    if (*p == ',') {
      p++;
      continue;
    }
    char key[64];
    p = json_parse_string(p, key, sizeof key);
    if (!p)
      break;
    p = json_skip_ws(p);
    if (*p != ':')
      break;
    p = json_skip_ws(p + 1);

    if (!strcmp(key, "id") && *p == '"') {
      p = json_parse_string(p, m->id, sizeof m->id);
    } else if (!strcmp(key, "name") && *p == '"') {
      p = json_parse_string(p, m->name, sizeof m->name);
    } else if (!strcmp(key, "version") && *p == '"') {
      p = json_parse_string(p, m->version, sizeof m->version);
    } else if (!strcmp(key, "category") && *p == '"') {
      p = json_parse_string(p, m->category, sizeof m->category);
    } else if (!strcmp(key, "priority") && (*p == '-' || isdigit((unsigned char)*p))) {
      char *end = NULL;
      m->priority = (int)strtol(p, &end, 10);
      p = end ? end : p + 1;
    } else if (!strcmp(key, "experimental")) {
      m->experimental = (!strncmp(p, "true", 4));
      p = json_skip_value(p);
    } else if (!strcmp(key, "gen2compat")) {
      m->gen2compat = (!strncmp(p, "true", 4));
      p = json_skip_value(p);
    } else if (!strcmp(key, "games") && *p == '[') {
      p++;
      m->game_count = 0;
      while (*p) {
        p = json_skip_ws(p);
        if (*p == ']') {
          p++;
          break;
        }
        if (*p == ',') {
          p++;
          continue;
        }
        if (*p == '"') {
          char item[24];
          p = json_parse_string(p, item, sizeof item);
          if (item[0] && m->game_count < 16)
            snprintf(m->games[m->game_count++], sizeof m->games[0], "%s", item);
        } else {
          p = json_skip_value(p);
        }
      }
    } else {
      p = json_skip_value(p);
    }
    if (!p)
      break;
  }
  return is_valid_mod_id(m->id);
}

static int game_gen_of(const char *game_id) {
  if (!game_id)
    return 0;
  if (!strcasecmp(game_id, "red") || !strcasecmp(game_id, "blue") || !strcasecmp(game_id, "yellow"))
    return 1;
  if (!strcasecmp(game_id, "gold") || !strcasecmp(game_id, "silver") || !strcasecmp(game_id, "crystal"))
    return 2;
  if (!strcasecmp(game_id, "firered") || !strcasecmp(game_id, "leafgreen") ||
      !strcasecmp(game_id, "ruby") || !strcasecmp(game_id, "sapphire") || !strcasecmp(game_id, "emerald"))
    return 3;
  return 0;
}

bool recomp_mod_supports_game(const struct recomp_mod *m, const char *game_id) {
  if (!m)
    return false;
  if (!game_id || !*game_id)
    return true; /* "ALL" view */
  int gen = game_gen_of(game_id);
  if (m->game_count == 0) {
    /* Per Gen1Recomp Manifest.lua: absent `games` defaults to Gen 1 (+ Gen 2 if gen2compat) */
    if (gen == 1)
      return true;
    if (gen == 2 && m->gen2compat)
      return true;
    return false;
  }
  for (int i = 0; i < m->game_count; i++) {
    const char *g = m->games[i];
    if (!strcasecmp(g, "all") || !strcasecmp(g, game_id))
      return true;
    if (gen == 1 && !strcasecmp(g, "gen1"))
      return true;
    if (gen == 2 && !strcasecmp(g, "gen2"))
      return true;
    if (gen == 3 && !strcasecmp(g, "gen3"))
      return true;
    if (!strcasecmp(g, "frlg") && (!strcasecmp(game_id, "firered") || !strcasecmp(game_id, "leafgreen")))
      return true;
    if (!strcasecmp(g, "rse") && (!strcasecmp(game_id, "ruby") || !strcasecmp(game_id, "sapphire") || !strcasecmp(game_id, "emerald")))
      return true;
  }
  return false;
}

/* ---- Lossless options.lua Parser & Atomic Writer ---- */

void recomp_options_init(struct recomp_options *opt) {
  if (!opt)
    return;
  memset(opt, 0, sizeof *opt);
  opt->by_version_migrated = true;
}

static const char *lua_skip_long_bracket(const char *p) {
  if (*p != '[')
    return p;
  const char *q = p + 1;
  int eq = 0;
  while (*q == '=') {
    eq++;
    q++;
  }
  if (*q != '[')
    return p;
  q++;
  while (*q) {
    if (*q == ']') {
      const char *r = q + 1;
      int cnt = 0;
      while (*r == '=') {
        cnt++;
        r++;
      }
      if (cnt == eq && *r == ']')
        return r + 1;
    }
    q++;
  }
  return q;
}

static const char *lua_skip_ws(const char *p) {
  while (p && *p) {
    if (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') {
      p++;
      continue;
    }
    if (p[0] == '-' && p[1] == '-') {
      p += 2;
      if (*p == '[') {
        const char *after = lua_skip_long_bracket(p);
        if (after != p) {
          p = after;
          continue;
        }
      }
      while (*p && *p != '\n')
        p++;
      continue;
    }
    break;
  }
  return p;
}

static const char *lua_parse_string(const char *p, char *out, size_t cap) {
  if (!p || (*p != '"' && *p != '\''))
    return NULL;
  char quote = *p++;
  size_t n = 0;
  while (*p && *p != quote) {
    char ch = *p++;
    if (ch == '\\' && *p) {
      char esc = *p++;
      switch (esc) {
      case 'n':  ch = '\n'; break;
      case 'r':  ch = '\r'; break;
      case 't':  ch = '\t'; break;
      case '\\': ch = '\\'; break;
      case '"':  ch = '"'; break;
      case '\'': ch = '\''; break;
      default:   ch = esc; break;
      }
    }
    if (out && n + 1 < cap)
      out[n++] = ch;
  }
  if (out && cap > 0)
    out[n] = 0;
  return *p == quote ? p + 1 : NULL;
}

static const char *lua_skip_value(const char *p) {
  p = lua_skip_ws(p);
  if (!p || !*p)
    return p;
  if (*p == '"' || *p == '\'') {
    const char *q = lua_parse_string(p, NULL, 0);
    return q ? q : p + 1;
  }
  if (*p == '[') {
    const char *after = lua_skip_long_bracket(p);
    if (after != p)
      return after;
  }
  if (*p == '{') {
    int depth = 1;
    p++;
    while (*p && depth > 0) {
      p = lua_skip_ws(p);
      if (!*p)
        break;
      if (*p == '"' || *p == '\'') {
        const char *q = lua_parse_string(p, NULL, 0);
        p = q ? q : p + 1;
        continue;
      }
      if (*p == '[') {
        const char *after = lua_skip_long_bracket(p);
        if (after != p) {
          p = after;
          continue;
        }
      }
      if (*p == '{')
        depth++;
      else if (*p == '}')
        depth--;
      p++;
    }
    return p;
  }
  /* Simple token or expression up to top-level ',' / ';' / '}' */
  int parens = 0;
  while (*p) {
    if (*p == '"' || *p == '\'') {
      const char *q = lua_parse_string(p, NULL, 0);
      p = q ? q : p + 1;
      continue;
    }
    if (p[0] == '-' && p[1] == '-') {
      p = lua_skip_ws(p);
      continue;
    }
    if (*p == '(')
      parens++;
    else if (*p == ')' && parens > 0)
      parens--;
    else if (parens == 0 && (*p == ',' || *p == ';' || *p == '}'))
      break;
    p++;
  }
  return p;
}

/* Parses either `ident =` or `["key"] =` inside a Lua table. Returns pointer past `=`, or NULL if unnamed element. */
static const char *lua_parse_key(const char *p, char *key_out, size_t cap) {
  p = lua_skip_ws(p);
  if (!p || !*p)
    return NULL;
  if (*p == '[') {
    const char *q = lua_skip_ws(p + 1);
    if (*q == '"' || *q == '\'') {
      q = lua_parse_string(q, key_out, cap);
      if (!q)
        return NULL;
      q = lua_skip_ws(q);
      if (*q != ']')
        return NULL;
      q = lua_skip_ws(q + 1);
      if (*q != '=')
        return NULL;
      return q + 1;
    }
    return NULL;
  }
  if (isalpha((unsigned char)*p) || *p == '_') {
    const char *start = p;
    while (isalnum((unsigned char)*p) || *p == '_')
      p++;
    const char *after = lua_skip_ws(p);
    if (*after != '=')
      return NULL;
    size_t len = (size_t)(p - start);
    if (len >= cap)
      len = cap - 1;
    memcpy(key_out, start, len);
    key_out[len] = 0;
    return after + 1;
  }
  return NULL;
}

static void parse_lua_bool_map(const char *val_start, struct recomp_mod_flag *flags, int *count) {
  *count = 0;
  const char *p = lua_skip_ws(val_start);
  if (!p || *p != '{')
    return;
  p++;
  while (*p) {
    p = lua_skip_ws(p);
    if (*p == '}' || !*p)
      break;
    if (*p == ',' || *p == ';') {
      p++;
      continue;
    }
    char key[96];
    const char *after_eq = lua_parse_key(p, key, sizeof key);
    if (!after_eq) {
      p = lua_skip_value(p);
      continue;
    }
    const char *vp = lua_skip_ws(after_eq);
    bool is_true = !strncmp(vp, "true", 4) && !isalnum((unsigned char)vp[4]) && vp[4] != '_';
    bool is_false = !strncmp(vp, "false", 5) && !isalnum((unsigned char)vp[5]) && vp[5] != '_';
    if ((is_true || is_false) && *count < RECOMP_MAX_MODS && key[0]) {
      snprintf(flags[*count].id, sizeof flags[0].id, "%s", key);
      flags[*count].enabled = is_true;
      (*count)++;
    }
    p = lua_skip_value(vp);
  }
}

static void parse_lua_mods_by_version(const char *val_start, struct recomp_options *opt) {
  opt->version_count = 0;
  const char *p = lua_skip_ws(val_start);
  if (!p || *p != '{')
    return;
  p++;
  while (*p) {
    p = lua_skip_ws(p);
    if (*p == '}' || !*p)
      break;
    if (*p == ',' || *p == ';') {
      p++;
      continue;
    }
    char ver[24];
    const char *after_eq = lua_parse_key(p, ver, sizeof ver);
    if (!after_eq) {
      p = lua_skip_value(p);
      continue;
    }
    const char *vp = lua_skip_ws(after_eq);
    if (*vp == '{' && ver[0] && opt->version_count < (RECOMP_GAME_COUNT + 4)) {
      struct recomp_ver_mods *vm = &opt->by_version[opt->version_count++];
      snprintf(vm->game_id, sizeof vm->game_id, "%s", ver);
      parse_lua_bool_map(vp, vm->flags, &vm->count);
    }
    p = lua_skip_value(vp);
  }
}

static void parse_lua_string_array(const char *val_start, char out[][96], int *count, int max_n) {
  *count = 0;
  const char *p = lua_skip_ws(val_start);
  if (!p || *p != '{')
    return;
  p++;
  while (*p) {
    p = lua_skip_ws(p);
    if (*p == '}' || !*p)
      break;
    if (*p == ',' || *p == ';') {
      p++;
      continue;
    }
    if (*p == '"' || *p == '\'') {
      char item[96];
      const char *q = lua_parse_string(p, item, sizeof item);
      if (q) {
        if (item[0] && *count < max_n)
          snprintf(out[(*count)++], 96, "%s", item);
        p = q;
        continue;
      }
    }
    p = lua_skip_value(p);
  }
}

static const char *find_options_table_open(const char *src) {
  const char *p = lua_skip_ws(src);
  if (!p)
    return NULL;
  if (!strncmp(p, "return", 6) && !isalnum((unsigned char)p[6]) && p[6] != '_')
    p = lua_skip_ws(p + 6);
  return (*p == '{') ? p : NULL;
}

static bool options_lua_path(char *out, size_t size) {
  char dir[PATH_MAX];
  if (!recomp_runtime_dir(dir, sizeof dir))
    return false;
  snprintf(out, size, "%s/options.lua", dir);
  return true;
}

bool recomp_load_options_lua(struct recomp_options *opt) {
  recomp_options_init(opt);
  char path[PATH_MAX + 32];
  if (!options_lua_path(path, sizeof path))
    return false;
  char *src = read_text_file(path, NULL);
  if (!src)
    return true; /* fresh install: defaults apply */

  const char *open = find_options_table_open(src);
  if (!open) {
    free(src);
    return false;
  }
  const char *p = open + 1;
  while (*p) {
    p = lua_skip_ws(p);
    if (*p == '}' || !*p)
      break;
    if (*p == ',' || *p == ';') {
      p++;
      continue;
    }
    char key[64];
    const char *after_eq = lua_parse_key(p, key, sizeof key);
    if (!after_eq) {
      p = lua_skip_value(p);
      continue;
    }
    const char *vp = lua_skip_ws(after_eq);
    if (!strcmp(key, "mods")) {
      parse_lua_bool_map(vp, opt->global_mods, &opt->global_count);
    } else if (!strcmp(key, "modsByVersion")) {
      parse_lua_mods_by_version(vp, opt);
    } else if (!strcmp(key, "modsByVersionMigrated")) {
      opt->by_version_migrated = !strncmp(vp, "true", 4);
    } else if (!strcmp(key, "modOrder")) {
      parse_lua_string_array(vp, opt->mod_order, &opt->order_count, RECOMP_MAX_MODS);
    }
    p = lua_skip_value(vp);
  }
  free(src);
  return true;
}

static bool is_lua_ident(const char *s) {
  static const char *const KW[] = {
    "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "if",
    "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while"
  };
  if (!s || !(isalpha((unsigned char)s[0]) || s[0] == '_'))
    return false;
  for (const char *p = s; *p; p++)
    if (!(isalnum((unsigned char)*p) || *p == '_'))
      return false;
  for (size_t i = 0; i < sizeof KW / sizeof KW[0]; i++)
    if (!strcmp(s, KW[i]))
      return false;
  return true;
}

static void write_lua_escaped_string(FILE *f, const char *s) {
  fputc('"', f);
  for (; s && *s; s++) {
    if (*s == '\\' || *s == '"') {
      fputc('\\', f);
      fputc(*s, f);
    } else if (*s == '\n') {
      fputs("\\n", f);
    } else if (*s == '\r') {
      fputs("\\r", f);
    } else if (*s == '\t') {
      fputs("\\t", f);
    } else {
      fputc(*s, f);
    }
  }
  fputc('"', f);
}

static void write_lua_key(FILE *f, const char *key) {
  if (is_lua_ident(key)) {
    fputs(key, f);
  } else {
    fputc('[', f);
    write_lua_escaped_string(f, key);
    fputc(']', f);
  }
}

static bool is_managed_option_key(const char *key) {
  return !strcmp(key, "mods") || !strcmp(key, "modsByVersion") ||
         !strcmp(key, "modsByVersionMigrated") || !strcmp(key, "modOrder");
}

bool recomp_save_options_lua(const struct recomp_options *opt) {
  if (!opt)
    return false;
  char dir[PATH_MAX], path[PATH_MAX + 32], tmp[PATH_MAX + 40], bak[PATH_MAX + 40];
  if (!recomp_runtime_dir(dir, sizeof dir))
    return false;
  if (!mkdir_p(dir))
    return false;
  recomp_ensure_portable();
  snprintf(path, sizeof path, "%s/options.lua", dir);
  snprintf(tmp, sizeof tmp, "%s.tmp", path);
  snprintf(bak, sizeof bak, "%s.bak", path);

  char *existing = read_text_file(path, NULL);
  FILE *out = fopen(tmp, "wb");
  if (!out) {
    free(existing);
    return false;
  }

  fputs("return {\n", out);

  /* Copy all unrelated top-level entries verbatim to guarantee lossless preservation */
  if (existing) {
    const char *open = find_options_table_open(existing);
    if (open) {
      const char *p = open + 1;
      while (*p) {
        p = lua_skip_ws(p);
        if (*p == '}' || !*p)
          break;
        if (*p == ',' || *p == ';') {
          p++;
          continue;
        }
        const char *entry_start = p;
        char key[64] = {0};
        const char *after_eq = lua_parse_key(p, key, sizeof key);
        const char *entry_end = after_eq ? lua_skip_value(after_eq) : lua_skip_value(p);
        /* Trim trailing whitespace from entry span */
        const char *trim_end = entry_end;
        while (trim_end > entry_start &&
               (trim_end[-1] == ' ' || trim_end[-1] == '\t' || trim_end[-1] == '\r' || trim_end[-1] == '\n'))
          trim_end--;

        if ((!after_eq || !is_managed_option_key(key)) && trim_end > entry_start) {
          fputs("  ", out);
          fwrite(entry_start, 1, (size_t)(trim_end - entry_start), out);
          fputs(",\n", out);
        }
        p = entry_end;
      }
    }
    free(existing);
  }

  /* Write managed mod sections */
  fputs("  mods = {\n", out);
  for (int i = 0; i < opt->global_count; i++) {
    fputs("    ", out);
    write_lua_key(out, opt->global_mods[i].id);
    fprintf(out, " = %s,\n", opt->global_mods[i].enabled ? "true" : "false");
  }
  fputs("  },\n", out);

  fputs("  modsByVersion = {\n", out);
  for (int v = 0; v < opt->version_count; v++) {
    const struct recomp_ver_mods *vm = &opt->by_version[v];
    if (!vm->game_id[0])
      continue;
    fputs("    ", out);
    write_lua_key(out, vm->game_id);
    fputs(" = {\n", out);
    for (int i = 0; i < vm->count; i++) {
      fputs("      ", out);
      write_lua_key(out, vm->flags[i].id);
      fprintf(out, " = %s,\n", vm->flags[i].enabled ? "true" : "false");
    }
    fputs("    },\n", out);
  }
  fputs("  },\n", out);

  fputs("  modsByVersionMigrated = true,\n", out);

  fputs("  modOrder = {\n", out);
  for (int i = 0; i < opt->order_count; i++) {
    fputs("    ", out);
    write_lua_escaped_string(out, opt->mod_order[i]);
    fputs(",\n", out);
  }
  fputs("  },\n", out);

  fputs("}\n", out);

  bool ok = !ferror(out) && fflush(out) == 0;
  if (ok) {
    (void)fsync(fileno(out));
  }
  if (fclose(out) != 0)
    ok = false;
  if (!ok) {
    remove(tmp);
    return false;
  }

  if (file_exists(path))
    copy_file_raw(path, bak);

  if (pd_rename(tmp, path) != 0) {
    remove(tmp);
    return false;
  }
  return true;
}

/* ---- Mod Option Query & Mutation ---- */

static const struct recomp_ver_mods *find_ver_mods_const(const struct recomp_options *opt, const char *game_id) {
  if (!opt || !game_id || !*game_id)
    return NULL;
  for (int i = 0; i < opt->version_count; i++)
    if (!strcasecmp(opt->by_version[i].game_id, game_id))
      return &opt->by_version[i];
  return NULL;
}

static struct recomp_ver_mods *find_or_add_ver_mods(struct recomp_options *opt, const char *game_id) {
  if (!opt || !game_id || !*game_id)
    return NULL;
  for (int i = 0; i < opt->version_count; i++)
    if (!strcasecmp(opt->by_version[i].game_id, game_id))
      return &opt->by_version[i];
  if (opt->version_count >= (RECOMP_GAME_COUNT + 4))
    return NULL;
  struct recomp_ver_mods *vm = &opt->by_version[opt->version_count++];
  memset(vm, 0, sizeof *vm);
  snprintf(vm->game_id, sizeof vm->game_id, "%s", game_id);
  return vm;
}

bool recomp_options_is_enabled(const struct recomp_options *opt, const char *game_id, const char *mod_id, bool experimental) {
  (void)experimental;
  if (!opt || !mod_id || !*mod_id)
    return false;
  /* Per-version flag overrides global */
  const struct recomp_ver_mods *vm = find_ver_mods_const(opt, game_id);
  if (vm) {
    for (int i = 0; i < vm->count; i++)
      if (!strcmp(vm->flags[i].id, mod_id))
        return vm->flags[i].enabled;
  }
  for (int i = 0; i < opt->global_count; i++)
    if (!strcmp(opt->global_mods[i].id, mod_id))
      return opt->global_mods[i].enabled;
  return false;
}

void recomp_options_set_enabled(struct recomp_options *opt, const char *game_id, const char *mod_id, bool enabled) {
  if (!opt || !mod_id || !*mod_id)
    return;
  opt->by_version_migrated = true;
  if (game_id && *game_id) {
    struct recomp_ver_mods *vm = find_or_add_ver_mods(opt, game_id);
    if (vm) {
      for (int i = 0; i < vm->count; i++) {
        if (!strcmp(vm->flags[i].id, mod_id)) {
          vm->flags[i].enabled = enabled;
          return;
        }
      }
      if (vm->count < RECOMP_MAX_MODS) {
        snprintf(vm->flags[vm->count].id, sizeof vm->flags[0].id, "%s", mod_id);
        vm->flags[vm->count].enabled = enabled;
        vm->count++;
      }
    }
    return;
  }
  /* Global toggle */
  for (int i = 0; i < opt->global_count; i++) {
    if (!strcmp(opt->global_mods[i].id, mod_id)) {
      opt->global_mods[i].enabled = enabled;
      return;
    }
  }
  if (opt->global_count < RECOMP_MAX_MODS) {
    snprintf(opt->global_mods[opt->global_count].id, sizeof opt->global_mods[0].id, "%s", mod_id);
    opt->global_mods[opt->global_count].enabled = enabled;
    opt->global_count++;
  }
}

bool recomp_options_move_order(struct recomp_options *opt, const char *const *ordered_ids, int count, const char *mod_id, int dir) {
  if (!opt || !ordered_ids || count < 2 || !mod_id || (dir != -1 && dir != 1))
    return false;
  int idx = -1;
  for (int i = 0; i < count; i++) {
    if (!strcmp(ordered_ids[i], mod_id)) {
      idx = i;
      break;
    }
  }
  if (idx < 0 || idx + dir < 0 || idx + dir >= count)
    return false;

  /* Rebuild mod_order starting from the current display order with the swap applied */
  char next[RECOMP_MAX_MODS][96];
  int n = count < RECOMP_MAX_MODS ? count : RECOMP_MAX_MODS;
  for (int i = 0; i < n; i++)
    snprintf(next[i], sizeof next[i], "%s", ordered_ids[i]);
  char tmp[96];
  memcpy(tmp, next[idx], sizeof tmp);
  memcpy(next[idx], next[idx + dir], sizeof next[idx]);
  memcpy(next[idx + dir], tmp, sizeof next[idx + dir]);

  /* Preserve any previously listed IDs that weren't in the current filtered view */
  for (int i = 0; i < opt->order_count && n < RECOMP_MAX_MODS; i++) {
    bool seen = false;
    for (int j = 0; j < n; j++)
      if (!strcmp(next[j], opt->mod_order[i]))
        seen = true;
    if (!seen)
      snprintf(next[n++], sizeof next[0], "%s", opt->mod_order[i]);
  }
  opt->order_count = n;
  for (int i = 0; i < n; i++)
    snprintf(opt->mod_order[i], sizeof opt->mod_order[i], "%s", next[i]);
  return true;
}

/* ---- Mod Scanning, Import (.zip), Delete ---- */

static int mod_sort_cmp(const void *a, const void *b) {
  const struct recomp_mod *x = a, *y = b;
  if (x->order_index >= 0 && y->order_index >= 0)
    return x->order_index - y->order_index;
  if (x->order_index >= 0)
    return -1;
  if (y->order_index >= 0)
    return 1;
  if (x->priority != y->priority)
    return x->priority - y->priority;
  return strcasecmp(x->id, y->id);
}

int recomp_scan_mods(const char *game_id, const struct recomp_options *opt, struct recomp_mod *out, int max_mods) {
  if (!out || max_mods <= 0)
    return 0;
  char rdir[PATH_MAX], mods_dir[PATH_MAX + 16];
  if (!recomp_runtime_dir(rdir, sizeof rdir))
    return 0;
  snprintf(mods_dir, sizeof mods_dir, "%s/mods", rdir);
  DIR *d = opendir(mods_dir);
  if (!d)
    return 0;

  int n = 0;
  struct dirent *e;
  while ((e = readdir(d)) != NULL && n < max_mods) {
    if (e->d_name[0] == '.')
      continue;
    char mdir[PATH_MAX], mjson[PATH_MAX + 32];
    if ((size_t)snprintf(mdir, sizeof mdir, "%s/%s", mods_dir, e->d_name) >= sizeof mdir)
      continue;
    if (!dir_exists(mdir))
      continue;
    snprintf(mjson, sizeof mjson, "%s/manifest.json", mdir);
    char *txt = read_text_file(mjson, NULL);
    if (!txt)
      continue;
    struct recomp_mod m;
    memset(&m, 0, sizeof m);
    bool ok = parse_manifest_json(txt, &m);
    free(txt);
    if (!ok)
      continue;
    if (!m.name[0])
      snprintf(m.name, sizeof m.name, "%s", m.id);
    snprintf(m.dir_path, sizeof m.dir_path, "%s", mdir);
    m.enabled = opt ? recomp_options_is_enabled(opt, game_id, m.id, m.experimental) : false;
    m.order_index = -1;
    if (opt) {
      for (int i = 0; i < opt->order_count; i++) {
        if (!strcmp(opt->mod_order[i], m.id)) {
          m.order_index = i;
          break;
        }
      }
    }
    out[n++] = m;
  }
  closedir(d);

  if (n > 1)
    qsort(out, (size_t)n, sizeof out[0], mod_sort_cmp);
  return n;
}

bool recomp_import_mod_zip(const char *zip_path, char *installed_id, size_t id_cap, char *err, size_t err_cap) {
  if (installed_id && id_cap)
    installed_id[0] = 0;
  if (err && err_cap)
    err[0] = 0;
  if (!zip_path || !*zip_path || !file_exists(zip_path)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Mod zip file not found");
    return false;
  }

  char rdir[PATH_MAX], mods_dir[PATH_MAX + 16], stage[PATH_MAX + 32];
  if (!recomp_runtime_dir(rdir, sizeof rdir)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Runtime directory not ready");
    return false;
  }
  snprintf(mods_dir, sizeof mods_dir, "%s/mods", rdir);
  snprintf(stage, sizeof stage, "%s/.import_tmp", mods_dir);
  if (!mkdir_p(mods_dir)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Cannot create mods folder");
    return false;
  }
  remove_tree(stage, 0);
  if (!mkdir_p(stage)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Cannot create staging folder");
    return false;
  }

#ifdef _WIN32
  static const char UNZIP_PS1[] =
    "param([string]$ZipPath, [string]$StageDir, [string]$LogFile)\n"
    "$ErrorActionPreference = 'Stop'\n"
    "try {\n"
    "  Expand-Archive -LiteralPath $ZipPath -DestinationPath $StageDir -Force\n"
    "  exit 0\n"
    "} catch {\n"
    "  if ($LogFile) { [System.IO.File]::WriteAllText($LogFile, $_.Exception.Message) }\n"
    "  exit 1\n"
    "}\n";
  if (run_ps1_script(UNZIP_PS1, zip_path, stage, rdir, err, err_cap) != 0) {
    remove_tree(stage, 0);
    return false;
  }
#else
  pid_t pid = fork();
  if (pid == 0) {
    char *argv[] = {"unzip", "-qo", (char *)zip_path, "-d", stage, NULL};
    execvp("unzip", argv);
    _exit(127);
  }
  int status = 0;
  if (pid < 0 || waitpid(pid, &status, 0) < 0 || !WIFEXITED(status) || WEXITSTATUS(status) != 0) {
    remove_tree(stage, 0);
    if (err && err_cap)
      snprintf(err, err_cap, "Failed to unpack mod zip");
    return false;
  }
#endif

  /* Locate manifest.json at zip root or one directory level deep */
  char mod_src[PATH_MAX] = {0};
  char manifest_path[PATH_MAX + 32];
  snprintf(manifest_path, sizeof manifest_path, "%s/manifest.json", stage);
  if (file_exists(manifest_path)) {
    snprintf(mod_src, sizeof mod_src, "%s", stage);
  } else {
    DIR *d = opendir(stage);
    struct dirent *e;
    while (d && (e = readdir(d)) != NULL) {
      if (e->d_name[0] == '.' || !strcmp(e->d_name, "__MACOSX"))
        continue;
      char sub[PATH_MAX], sub_m[PATH_MAX + 32];
      snprintf(sub, sizeof sub, "%s/%s", stage, e->d_name);
      snprintf(sub_m, sizeof sub_m, "%s/manifest.json", sub);
      if (dir_exists(sub) && file_exists(sub_m)) {
        snprintf(mod_src, sizeof mod_src, "%s", sub);
        snprintf(manifest_path, sizeof manifest_path, "%s", sub_m);
        break;
      }
    }
    if (d)
      closedir(d);
  }

  if (!mod_src[0]) {
    remove_tree(stage, 0);
    if (err && err_cap)
      snprintf(err, err_cap, "No manifest.json found in zip");
    return false;
  }

  char *txt = read_text_file(manifest_path, NULL);
  struct recomp_mod parsed;
  memset(&parsed, 0, sizeof parsed);
  bool valid = txt && parse_manifest_json(txt, &parsed);
  free(txt);
  if (!valid) {
    remove_tree(stage, 0);
    if (err && err_cap)
      snprintf(err, err_cap, "Invalid manifest.json or mod id");
    return false;
  }

  /* Install into mods/<id>/ while preserving existing baseroms/ */
  char dst[PATH_MAX], baseroms[PATH_MAX + 16], saved_base[PATH_MAX + 32];
  snprintf(dst, sizeof dst, "%s/%s", mods_dir, parsed.id);
  snprintf(baseroms, sizeof baseroms, "%s/baseroms", dst);
  snprintf(saved_base, sizeof saved_base, "%s/.baseroms_keep_%s", mods_dir, parsed.id);

  bool kept_baseroms = false;
  if (dir_exists(baseroms)) {
    remove_tree(saved_base, 0);
    kept_baseroms = copy_tree_skip_baseroms(baseroms, saved_base, false, 0);
  }

  remove_tree(dst, 0);
  bool copied = copy_tree_skip_baseroms(mod_src, dst, kept_baseroms, 0);

  if (kept_baseroms) {
    copy_tree_skip_baseroms(saved_base, baseroms, false, 0);
    remove_tree(saved_base, 0);
  }

  remove_tree(stage, 0);
  if (!copied) {
    if (err && err_cap)
      snprintf(err, err_cap, "Failed to install mod files");
    return false;
  }
  if (installed_id && id_cap)
    snprintf(installed_id, id_cap, "%s", parsed.id);
  return true;
}

bool recomp_delete_mod(const char *mod_id, char *err, size_t err_cap) {
  if (err && err_cap)
    err[0] = 0;
  if (!is_valid_mod_id(mod_id)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Invalid mod id");
    return false;
  }
  char rdir[PATH_MAX], target[PATH_MAX + 128];
  if (!recomp_runtime_dir(rdir, sizeof rdir))
    return false;
  snprintf(target, sizeof target, "%s/mods/%s", rdir, mod_id);
  if (dir_exists(target) && !remove_tree(target, 0)) {
    if (err && err_cap)
      snprintf(err, err_cap, "Could not delete mod folder");
    return false;
  }

  /* Clean mod_id out of options.lua */
  struct recomp_options opt;
  if (recomp_load_options_lua(&opt)) {
    for (int i = 0; i < opt.global_count; ) {
      if (!strcmp(opt.global_mods[i].id, mod_id)) {
        memmove(&opt.global_mods[i], &opt.global_mods[i + 1], (size_t)(opt.global_count - i - 1) * sizeof opt.global_mods[0]);
        opt.global_count--;
      } else
        i++;
    }
    for (int v = 0; v < opt.version_count; v++) {
      struct recomp_ver_mods *vm = &opt.by_version[v];
      for (int i = 0; i < vm->count; ) {
        if (!strcmp(vm->flags[i].id, mod_id)) {
          memmove(&vm->flags[i], &vm->flags[i + 1], (size_t)(vm->count - i - 1) * sizeof vm->flags[0]);
          vm->count--;
        } else
          i++;
      }
    }
    for (int i = 0; i < opt.order_count; ) {
      if (!strcmp(opt.mod_order[i], mod_id)) {
        memmove(opt.mod_order[i], opt.mod_order[i + 1], (size_t)(opt.order_count - i - 1) * sizeof opt.mod_order[0]);
        opt.order_count--;
      } else
        i++;
    }
    recomp_save_options_lua(&opt);
  }
  return true;
}
