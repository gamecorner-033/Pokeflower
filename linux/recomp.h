/* Gen1Recomp (Gen 1-3) integration and Mod Manager backend for PokeFlower Desktop.
 *
 * Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC
 * (https://github.com/bryanthaboi/gen1recomp)
 */
#ifndef POCKET_RECOMP_H
#define POCKET_RECOMP_H

#include <limits.h>
#include <stdbool.h>
#include <stddef.h>

#define RECOMP_ATTRIBUTION \
  "Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC (https://github.com/bryanthaboi/gen1recomp)"

#define RECOMP_MAX_MODS 128
#define RECOMP_GAME_COUNT 11
#define RECOMP_MODE_INHERIT (-1)

typedef enum {
  RECOMP_MODE_AUTO = 0,
  RECOMP_MODE_RECOMP = 1,
  RECOMP_MODE_EMULATOR = 2,
} recomp_engine_mode_t;

struct recomp_game_info {
  const char *id;         /* "red", "blue", "yellow", "gold", "silver", "crystal", "firered", "leafgreen", "ruby", "sapphire", "emerald" */
  const char *name;       /* "Pokemon Red", ... */
  const char *revision;   /* "1.0", "1.1", "1.2" */
  int gen;                /* 1, 2, or 3 */
  const char *layout;     /* "gen1", "gs", "crystal", "frlg", "rse" */
  long expected_size;     /* exact vanilla ROM byte length */
  const char *sha1;       /* 40-char lowercase SHA-1 hex */
};

struct recomp_mod {
  char id[96];
  char name[128];
  char version[32];
  char category[32];
  char games[16][24];
  int game_count;
  bool gen2compat;
  int priority;
  bool experimental;
  char dir_path[PATH_MAX];
  bool enabled;           /* resolved for the queried game_id (or global when game_id is NULL) */
  int order_index;        /* index in modOrder, or -1 if unlisted */
};

struct recomp_mod_flag {
  char id[96];
  bool enabled;
};

struct recomp_ver_mods {
  char game_id[24];
  struct recomp_mod_flag flags[RECOMP_MAX_MODS];
  int count;
};

struct recomp_options {
  struct recomp_mod_flag global_mods[RECOMP_MAX_MODS];
  int global_count;
  struct recomp_ver_mods by_version[RECOMP_GAME_COUNT + 4];
  int version_count;
  bool by_version_migrated;
  char mod_order[RECOMP_MAX_MODS][96];
  int order_count;
};

/* Lifecycle & configuration */
void recomp_init(const char *data_dir, const char *saves_dir);
const char *recomp_mode_name(recomp_engine_mode_t mode);
const char *recomp_mode_label(recomp_engine_mode_t mode);
recomp_engine_mode_t recomp_mode_parse(const char *str);
recomp_engine_mode_t recomp_get_global_mode(void);
void recomp_set_global_mode(recomp_engine_mode_t mode);
void recomp_set_mode_callback(void (*cb)(recomp_engine_mode_t mode));

/* Per-ROM engine override stored in <savesDir>/pokedaisy/recomp-engines.txt */
int recomp_get_rom_override(const char *saves_dir, const char *rom_file);
bool recomp_set_rom_override(const char *saves_dir, const char *rom_file, int mode);
recomp_engine_mode_t recomp_effective_mode(const char *saves_dir, const char *rom_file);
/* Returns true if this eligible ROM should launch via Gen1Recomp.
 * Sets *needs_install = true when mode is RECOMP_MODE_RECOMP and runtime is missing. */
bool recomp_should_use(const char *saves_dir, const char *rom_file, bool *needs_install);

/* Vanilla Gen 1-3 ROM identification (exact 18 SHA-1 hashes + byte lengths, cached per path+mtime) */
const struct recomp_game_info *recomp_match_sha1(const char *sha1_hex, long rom_size);
const struct recomp_game_info *recomp_identify_rom(const char *rom_path);
const char *recomp_game_id_at(int index);
const char *recomp_game_label(const char *game_id);

/* Managed runtime (DATA/recomp/ + portable.txt) */
bool recomp_runtime_dir(char *out, size_t size);
bool recomp_exe_path(char *out, size_t size);
bool recomp_is_installed(void);
void recomp_refresh_installed(void);
bool recomp_installed_version(char *out, size_t size);
bool recomp_ensure_portable(void);
bool recomp_install_runtime(char *err, size_t err_cap);
int recomp_launch_game(const char *rom_path, const char *game_id, char *err, size_t err_cap);

/* Gen 1-3 Mod Manager & lossless options.lua persistence */
bool recomp_mod_supports_game(const struct recomp_mod *m, const char *game_id);
void recomp_options_init(struct recomp_options *opt);
bool recomp_load_options_lua(struct recomp_options *opt);
bool recomp_save_options_lua(const struct recomp_options *opt);
bool recomp_options_is_enabled(const struct recomp_options *opt, const char *game_id, const char *mod_id, bool experimental);
void recomp_options_set_enabled(struct recomp_options *opt, const char *game_id, const char *mod_id, bool enabled);
bool recomp_options_move_order(struct recomp_options *opt, const char *const *ordered_ids, int count, const char *mod_id, int dir);
int recomp_scan_mods(const char *game_id, const struct recomp_options *opt, struct recomp_mod *out, int max_mods);
bool recomp_import_mod_zip(const char *zip_path, char *installed_id, size_t id_cap, char *err, size_t err_cap);
bool recomp_delete_mod(const char *mod_id, char *err, size_t err_cap);

#endif
