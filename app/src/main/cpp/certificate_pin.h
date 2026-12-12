/* SPDX-License-Identifier: Apache-2.0 */
#ifndef SWINGRDP_CERTIFICATE_PIN_H
#define SWINGRDP_CERTIFICATE_PIN_H
#include <stdbool.h>
#include <stddef.h>

static inline bool certificate_sha256(const char* source, char result[65])
{
    if (!source || !*source) return false;
    size_t size = 0;
    for (const char* it = source; *it; ++it) {
        char value = *it;
        if (value == ':') continue;
        if (value >= 'A' && value <= 'F') value = (char)(value + ('a' - 'A'));
        if (size == 64 || !((value >= '0' && value <= '9') || (value >= 'a' && value <= 'f')))
            return false;
        result[size++] = value;
    }
    if (size != 64) return false;
    result[64] = '\0';
    return true;
}

static inline bool certificate_pin_equals(const char* approved, const char* offered)
{
    char a[65], b[65];
    if (!certificate_sha256(approved, a) || !certificate_sha256(offered, b)) return false;
    unsigned int difference = 0;
    for (size_t i = 0; i < 64; ++i) difference |= (unsigned int)(a[i] ^ b[i]);
    return difference == 0;
}
#endif
