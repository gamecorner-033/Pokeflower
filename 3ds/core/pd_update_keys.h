/* The keys a release's list of files may be signed with (pd_update.h): the public halves, 32 bytes each. The private ones are the
 * owner's alone (~/.config/pokedaisy/update-signing, never in the repo or CI). `python3 scripts/sign_update.py --new-key 1` makes
 * one and prints the line for here; a second, spare one lets a lost or leaked key be replaced without stranding old versions.
 * Empty: the builds offer a new release's page and never install. */
#ifndef PD_UPDATE_KEYS_H
#define PD_UPDATE_KEYS_H

#include <stdint.h>

static const uint8_t PD_UPDATE_KEYS[][32] = {
    { 0 }, /* the end of the table: never a key */
};

#endif
