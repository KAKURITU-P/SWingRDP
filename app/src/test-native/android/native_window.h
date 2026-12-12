/* SPDX-License-Identifier: Apache-2.0 */
#ifndef SWINGRDP_TEST_NATIVE_WINDOW_H
#define SWINGRDP_TEST_NATIVE_WINDOW_H

#include <stdatomic.h>
#include <stdint.h>

#define WINDOW_FORMAT_RGBX_8888 2

typedef struct ANativeWindow {
    atomic_int refs;
    atomic_int posts;
    uint8_t pixel[4];
} ANativeWindow;

typedef struct {
    void* bits;
    int32_t width;
    int32_t height;
    int32_t stride;
} ANativeWindow_Buffer;

void ANativeWindow_acquire(ANativeWindow* window);
void ANativeWindow_release(ANativeWindow* window);
int ANativeWindow_setBuffersGeometry(ANativeWindow* window, int32_t width, int32_t height, int32_t format);
int ANativeWindow_lock(ANativeWindow* window, ANativeWindow_Buffer* buffer, void* dirty);
int ANativeWindow_unlockAndPost(ANativeWindow* window);
#endif
