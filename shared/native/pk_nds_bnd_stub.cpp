// Stub BananaDS dispatch symbols for iOS multi-core builds (melonDS + DSperate only; BananaDS is Android-only).
#include "pk_nds_cores.h"

#include <cstring>

extern "C" {

bool pk_ndsb_init(const char*, const char*, int) { return false; }
void pk_ndsb_deinit(void) {}
bool pk_ndsb_active(void) { return false; }
void pk_ndsb_set_language(int) {}
void pk_ndsb_main_first(bool) {}

void pk_ndsb_set_keys(uint32_t) {}
void pk_ndsb_touch(bool, int, int) {}
void pk_ndsb_run_frame(void) {}
uint32_t* pk_ndsb_top(void) { return nullptr; }
uint32_t* pk_ndsb_bottom(void) { return nullptr; }
bool pk_ndsb_set_top_out(uint32_t*, size_t) { return false; }
bool pk_ndsb_used_top_out(void) { return false; }
void pk_ndsb_sync_top(void) {}
void pk_ndsb_set_bottom_needed(bool) {}
int pk_ndsb_read_audio(int16_t*, int) { return 0; }
void pk_ndsb_set_audio_rate(double) {}
bool pk_ndsb_flush_save(void) { return false; }
bool pk_ndsb_save_read_only(void) { return false; }
int pk_ndsb_finish_save(int) { return 0; }
bool pk_ndsb_save_state(const char*) { return false; }
bool pk_ndsb_load_state(const char*) { return false; }
int pk_ndsb_state_matches_save(const char*) { return -1; }
void pk_ndsb_read(uint32_t, uint8_t* dst, int len) { if (dst && len > 0) std::memset(dst, 0, (size_t) len); }
bool pk_ndsb_write(uint32_t, const uint8_t*, int) { return false; }
int pk_ndsb_field_bits(void) { return 0; }
int pk_ndsb_action(int, const uint32_t[4]) { return 0; }
int pk_ndsb_action_status(int) { return -1; }
bool pk_ndsb_action_results(int, uint32_t*) { return false; }
void pk_ndsb_item5_effect(const uint32_t[6]) {}
void pk_ndsb_action_cancel(void) {}
void pk_ndsb_set_wild_off(bool) {}
bool pk_ndsb_code_write(uint32_t, const uint8_t*, int) { return false; }
void pk_ndsb_set_keep_start_menu(bool) {}
void pk_ndsb_set_exp_share(int, uint32_t) {}
void pk_ndsb_set_level_cap(int) {}
void pk_ndsb_set_always_catch(bool) {}
void pk_ndsb_set_low_hp_quiet(bool) {}
void pk_ndsb_set_easy_fishing(bool) {}
void pk_ndsb_set_field_poison_quiet(bool) {}
void pk_ndsb_set_hm_free(bool) {}
void pk_ndsb_set_hm_owned(uint32_t) {}
void pk_ndsb_set_wild_pin(int, int, int, const uint32_t*, int, int, int) {}
void pk_ndsb_set_wild_pin_writes(int, const uint32_t*, int) {}
int pk_ndsb_wild_pin_state(void) { return 0; }
void pk_ndsb_set_cpu_boost(bool) {}
bool pk_ndsb_slot2_put(const uint8_t*, size_t, const uint8_t*, size_t) { return false; }
bool pk_ndsb_slot2_in(void) { return false; }
size_t pk_ndsb_slot2_save(uint8_t*, size_t) { return 0; }
void pk_ndsb_set_smooth(bool) {}
void pk_ndsb_set_battle_zoom(int) {}
int pk_ndsb_set_cheats(const uint32_t*, int, const int32_t*, int) { return -1; }
void pk_ndsb_set_wild_rates(const int32_t*, int) {}
void pk_ndsb_keep_itcm(uint32_t, const uint8_t*, uint32_t) {}
void pk_ndsb_set_other_version(const int32_t*, int) {}
void pk_ndsb_set_kit_port(int, const char*, int, const uint32_t*, int) {}
void pk_ndsb_set_kit_arm9(uint32_t, uint32_t) {}
void pk_ndsb_set_window(struct ANativeWindow*) {}
const uint8_t* pk_ndsb_dtcm(void) { return nullptr; }
int pk_ndsb_bgm(void) { return -1; }
int pk_ndsb_bgm_state(void) { return -1; }
bool pk_ndsb_music_start(void) { return false; }
int pk_ndsb_music_read(int16_t*, int) { return 0; }
void pk_ndsb_music_fade_out(int) {}
void pk_ndsb_music_stop(void) {}
void pk_ndsb_wide_enable(bool) {}
void pk_ndsb_set_draw(bool, bool) {}
bool pk_ndsb_frame_drawn(void) { return false; }
bool pk_ndsb_wide_draw(uint32_t*, int, int, int, int) { return false; }
int pk_ndsb_wide_scene(void) { return 0; }
int pk_ndsb_fade(void) { return 0; }
void pk_ndsb_wide_window(int, int, int, int) {}
void pk_ndsb_set_scale(int) {}
int pk_ndsb_scale(void) { return 1; }
int pk_ndsb_gpu_supported(void) { return 0; }
bool pk_ndsb_gpu_waits(void) { return false; }
bool pk_ndsb_presented(void) { return false; }
bool pk_ndsb_gpu_frame_info(int64_t, int32_t[6]) { return false; }
bool pk_ndsb_rom_code(char out[5]) { if (out) out[0] = '\0'; return false; }
int pk_ndsb_rom_revision(void) { return 0; }
uint32_t pk_ndsb_rom_size(void) { return 0; }
bool pk_ndsb_rom_mmap(void) { return false; }
#ifdef __APPLE__
void* pk_ndsb_iosurface_acquire(int32_t[6], int64_t*) { return nullptr; }
void pk_ndsb_iosurface_release(int64_t) {}
void pk_ndsb_gpu_disable(void) {}
#endif

} // extern "C"
