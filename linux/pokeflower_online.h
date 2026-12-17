/* PokeFlower Online Hub & Live DS Bridge for Windows/Desktop (pokeflower_online.h).
 * Connects PokeFlower.exe to the Oracle Cloud Hub (150.136.49.161:9010) with full parity:
 *   - Live Heartbeat, Gym Clear & Elite 4 Tracking (Rematches, Teams, Moves Used)
 *   - Live PFB1 Online Battle Mailbox Bridge (0x023F8000 in HG Reloaded Main RAM)
 *   - Live PC Box Read / Deposit / Withdraw / Trade Injection (Gen 4 PK4 & Gen 5 PK5)
 *   - PokeStore Editor & Legal PK4/PK5 Pokemon Generator
 *   - Runtime ROM Trainer Sprite Extraction (/a/0/5/8 & /a/0/7/1 — zero repo assets)
 *   - Full Interactive Online Hub Web UI served on /<code>/online
 */
#ifndef POKEFLOWER_ONLINE_H
#define POKEFLOWER_ONLINE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Initialize / update the currently loaded ROM path and save directory. */
void pf_online_set_game(const char *rom_path, const char *save_dir);

/* Called periodically from the emulation loop with direct pointers to NDS Main RAM (4MB) and Battery Save RAM. */
void pf_online_tick(uint8_t *main_ram, size_t ram_size, uint8_t *save_ram, size_t save_size);

/* Shut down background threads and free resources cleanly on exit. */
void pf_online_shutdown(void);

/* Open the local PokeFlower Online Hub UI in the system browser (returns true if launched). */
bool pf_online_open_browser(const char *base_web_url);

/* HTTP dispatcher called by linux/web.c for any path starting with "/online".
 * Returns true if the request was handled (response written into out_status, out_ctype, out_body, out_len).
 * Caller must free(*out_body) when non-NULL.
 */
bool pf_online_handle_http(
    const char *method,
    const char *path,
    const char *query,
    const char *req_body,
    size_t req_body_len,
    int *out_status,
    const char **out_ctype,
    unsigned char **out_body,
    size_t *out_len
);

#ifdef __cplusplus
}
#endif

#endif /* POKEFLOWER_ONLINE_H */
