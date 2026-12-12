/* SPDX-License-Identifier: Apache-2.0 */
#include "surface_renderer.h"

#include <assert.h>
#include <stdio.h>
#include <time.h>

void ANativeWindow_acquire(ANativeWindow* window) { atomic_fetch_add(&window->refs, 1); }
void ANativeWindow_release(ANativeWindow* window) { atomic_fetch_sub(&window->refs, 1); }
int ANativeWindow_setBuffersGeometry(ANativeWindow* window, int32_t w, int32_t h, int32_t format)
{
    assert(w == 1 && h == 1 && format == WINDOW_FORMAT_RGBX_8888);
    return 0;
}
int ANativeWindow_lock(ANativeWindow* window, ANativeWindow_Buffer* buffer, void* dirty)
{
    *buffer = (ANativeWindow_Buffer){ window->pixel, 1, 1, 1 };
    return 0;
}
int ANativeWindow_unlockAndPost(ANativeWindow* window)
{
    atomic_fetch_add(&window->posts, 1);
    return 0;
}

static void await_frame(ANativeWindow* window, uint8_t red)
{
    struct timespec delay = { 0, 2000000L };
    for (int i = 0; i < 500 && atomic_load(&window->posts) == 0; ++i)
        nanosleep(&delay, NULL);
    assert(atomic_load(&window->posts) == 1 && window->pixel[0] == red);
}

int main(void)
{
    SurfaceRenderer* renderer = surface_renderer_new();
    assert(renderer);
    ANativeWindow old = { .refs = 1 };
    ANativeWindow replacement = { .refs = 1 };
    uint8_t first[4] = { 14, 0, 0, 255 };
    uint8_t latest[4] = { 92, 0, 0, 255 };
    surface_renderer_set_window(renderer, &old);
    surface_renderer_frame(renderer, first, 1, 1, 4);
    await_frame(&old, 14);
    surface_renderer_set_window(renderer, NULL);
    assert(atomic_load(&old.refs) == 1);
    surface_renderer_frame(renderer, latest, 1, 1, 4);
    surface_renderer_set_window(renderer, &replacement);
    await_frame(&replacement, 92);
    assert(atomic_load(&old.posts) == 1);
    surface_renderer_stop(renderer);
    assert(atomic_load(&replacement.refs) == 1);
    puts("PASS: detached frames do not draw into an old Surface; latest frame replay and reference release");
    return 0;
}
