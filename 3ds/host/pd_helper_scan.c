#include "pd_helper_scan.h"

#include <stdlib.h>
#include <string.h>

#include "../../shared/src/commonMain/cpp/pk_rom_touch.h"
#include "../core/pd_romart.h"

#define FACT "helpers"

struct pd_helper_search {
    struct pd_qol_search qol;
    struct pd_beep_search beep;
    struct pd_site_search poison;
    struct pd_catch_search ball;
    struct pd_fish_search fish;
};

struct pd_helper_search* pd_helper_search_begin(void) { return calloc(1, sizeof(struct pd_helper_search)); }

// Which search a halfword's top byte can start: most of a ROM is none's, and goes by with one look at the table.
enum { NONE, QOL, BEEP, POISON, BALL, FISH };
static const uint8_t CLASS[256] = {
    [0x20] = BEEP, [0x21] = FISH, [0x42] = FISH, [0x7D] = POISON, [0xB5] = QOL,
    [0x28] = BALL, [0x29] = BALL, [0x2A] = BALL, [0x2B] = BALL, [0x2C] = BALL, [0x2D] = BALL, [0x2E] = BALL, [0x2F] = BALL,
};

static void step_one(struct pd_helper_search* t, const uint8_t* rom, size_t size, size_t o) {
    switch (CLASS[rom[o + 1]]) {
    case QOL: pd_qol_try(&t->qol, rom, size, o); break;
    case BEEP: pd_beep_try(&t->beep, rom, size, o); break;
    case POISON: pd_poison_try(&t->poison, rom, size, o); break;
    case BALL: pd_catch_try(&t->ball, rom, size, o); break;
    case FISH: pd_fish_try(&t->fish, rom, size, o); break;
    default: break;
    }
}

void pd_helper_search_step(struct pd_helper_search* t, const uint8_t* rom, size_t size, size_t from, size_t to) {
    for (size_t o = from & ~(size_t) 3; o < to && o + 4 <= size; o += 4) {
        uint32_t w;
        memcpy(&w, rom + o, 4); // little-endian, as every device here is
        if (CLASS[w >> 8 & 0xFF] | CLASS[w >> 24]) {
            step_one(t, rom, size, o);
            if (t->ball.at) pd_catch_word(&t->ball, rom, (uint32_t) o, w);
            if (t->fish.bite) pd_fish_word(&t->fish, (uint32_t) o, w);
            step_one(t, rom, size, o + 2);
        } else {
            if (t->ball.at) pd_catch_word(&t->ball, rom, (uint32_t) o, w);
            if (t->fish.bite) pd_fish_word(&t->fish, (uint32_t) o, w);
        }
    }
}

void pd_helper_search_end(struct pd_helper_search* t, const uint8_t* rom, size_t size, uint32_t sites[PD_HELPER_SITES]) {
    memset(sites, 0, PD_HELPER_SITES * sizeof *sites);
    if (!t) return;
    sites[PD_SITE_HM_CHECK] = pd_site_end(&t->qol.check);
    sites[PD_SITE_HM_SURF] = pd_site_end(&t->qol.surf);
    sites[PD_SITE_GETEXP] = pd_qol_getexp_site(&t->qol);
    sites[PD_SITE_BEEP] = pd_beep_end(&t->beep);
    sites[PD_SITE_POISON] = pd_site_end(&t->poison);
    sites[PD_SITE_CATCH] = size < 64 ? 0 : pd_catch_end(&t->ball, rom, size);
    if (pd_fish_end(&t->fish, rom, size)) {
        sites[PD_SITE_BITE] = t->fish.bite;
        sites[PD_SITE_DOTS] = t->fish.dots;
    }
    free(t);
}

bool pd_helper_sites_kept(const struct pd_game* g) {
    uint32_t sites[PD_HELPER_SITES];
    return pd_romart_facts_get(g, FACT, sites, PD_HELPER_SITES);
}

void pd_helper_sites_keep(const struct pd_game* g, const uint32_t sites[PD_HELPER_SITES]) {
    pd_romart_facts_set(g, FACT, sites, PD_HELPER_SITES);
}

void pd_helper_sites(const struct pd_game* g, uint32_t sites[PD_HELPER_SITES]) {
    if (pd_romart_facts_get(g, FACT, sites, PD_HELPER_SITES)) return;
    struct pd_helper_search* t = pd_helper_search_begin();
    for (size_t o = 0; t && o < g->romSize; o += PK_ROM_PIECE) {
        pk_rom_walk(g->rom, g->romSize, o, PD_HELPER_AHEAD);
        pd_helper_search_step(t, g->rom, g->romSize, o, g->romSize - o < PK_ROM_PIECE ? g->romSize : o + PK_ROM_PIECE);
    }
    const bool found = t != NULL;
    pd_helper_search_end(t, g->rom, g->romSize, sites);
    if (found) pd_helper_sites_keep(g, sites);
}
