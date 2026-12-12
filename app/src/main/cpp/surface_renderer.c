/* SPDX-License-Identifier: Apache-2.0 */
#include "surface_renderer.h"

#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

struct SurfaceRenderer {
    atomic_uint references;
    pthread_mutex_t state;
    pthread_mutex_t present;
    pthread_cond_t changed;
    pthread_t worker;
    bool stop;
    bool pending;
    ANativeWindow* window;
    uint8_t* pixels;
    size_t capacity;
    uint32_t width;
    uint32_t height;
};

static bool reserve(uint8_t** data, size_t* capacity, size_t bytes)
{
    if (*capacity >= bytes) return true;
    uint8_t* memory = realloc(*data, bytes);
    if (!memory) return false;
    *data = memory;
    *capacity = bytes;
    return true;
}

static void blit(ANativeWindow* window, const uint8_t* pixels, uint32_t width, uint32_t height)
{
    if (ANativeWindow_setBuffersGeometry(window, (int32_t)width, (int32_t)height,
                                         WINDOW_FORMAT_RGBX_8888) != 0) return;
    ANativeWindow_Buffer buffer;
    if (ANativeWindow_lock(window, &buffer, NULL) != 0) return;
    if (buffer.bits && buffer.width >= (int32_t)width &&
        buffer.height >= (int32_t)height && buffer.stride >= (int32_t)width) {
        const size_t stride = (size_t)width * 4;
        for (uint32_t y = 0; y < height; ++y)
            memcpy((uint8_t*)buffer.bits + (size_t)y * (size_t)buffer.stride * 4,
                   pixels + (size_t)y * stride, stride);
    }
    ANativeWindow_unlockAndPost(window);
}

static void* render_thread(void* argument)
{
    SurfaceRenderer* r = argument;
    uint8_t* snapshot = NULL;
    size_t capacity = 0;
    for (;;) {
        pthread_mutex_lock(&r->state);
        while (!r->stop && !(r->pending && r->window && r->width))
            pthread_cond_wait(&r->changed, &r->state);
        const bool done = r->stop;
        pthread_mutex_unlock(&r->state);
        if (done) break;

        // A destroy callback waits for the old drawing operation, never for the RDP thread.
        pthread_mutex_lock(&r->present);
        pthread_mutex_lock(&r->state);
        ANativeWindow* window = r->window;
        const uint32_t width = r->width;
        const uint32_t height = r->height;
        const size_t bytes = (size_t)width * height * 4;
        const bool ready = !r->stop && window && width && r->pending;
        if (ready) r->pending = false;
        const bool render = ready && reserve(&snapshot, &capacity, bytes);
        if (render) memcpy(snapshot, r->pixels, bytes);
        pthread_mutex_unlock(&r->state);

        if (render) blit(window, snapshot, width, height);
        pthread_mutex_unlock(&r->present);
    }
    free(snapshot);
    return NULL;
}

SurfaceRenderer* surface_renderer_new(void)
{
    SurfaceRenderer* r = calloc(1, sizeof(*r));
    if (!r) return NULL;
    atomic_init(&r->references, 1);
    if (pthread_mutex_init(&r->state, NULL) != 0) goto no_state;
    if (pthread_mutex_init(&r->present, NULL) != 0) goto no_present;
    if (pthread_cond_init(&r->changed, NULL) != 0) goto no_condition;
    if (pthread_create(&r->worker, NULL, render_thread, r) != 0) goto no_thread;
    return r;

no_thread:
    pthread_cond_destroy(&r->changed);
no_condition:
    pthread_mutex_destroy(&r->present);
no_present:
    pthread_mutex_destroy(&r->state);
no_state:
    free(r);
    return NULL;
}

void surface_renderer_retain(SurfaceRenderer* r)
{
    atomic_fetch_add(&r->references, 1);
}

void surface_renderer_release(SurfaceRenderer* r)
{
    if (atomic_fetch_sub(&r->references, 1) != 1) return;
    if (r->window) ANativeWindow_release(r->window);
    free(r->pixels);
    pthread_cond_destroy(&r->changed);
    pthread_mutex_destroy(&r->present);
    pthread_mutex_destroy(&r->state);
    free(r);
}

void surface_renderer_stop(SurfaceRenderer* r)
{
    if (!r) return;
    pthread_mutex_lock(&r->state);
    r->stop = true;
    pthread_cond_signal(&r->changed);
    pthread_mutex_unlock(&r->state);
    pthread_join(r->worker, NULL);
    surface_renderer_release(r);
}

void surface_renderer_set_window(SurfaceRenderer* r, ANativeWindow* window)
{
    if (window) ANativeWindow_acquire(window);
    pthread_mutex_lock(&r->present);
    pthread_mutex_lock(&r->state);
    if (!r->stop) {
        ANativeWindow* old = r->window;
        r->window = window;
        window = old;
        r->pending = true;
        pthread_cond_signal(&r->changed);
    }
    pthread_mutex_unlock(&r->state);
    pthread_mutex_unlock(&r->present);
    if (window) ANativeWindow_release(window);
}

void surface_renderer_frame(SurfaceRenderer* r, const uint8_t* rgbx,
                            uint32_t width, uint32_t height, size_t stride)
{
    if (!rgbx || width == 0 || height == 0 || width > 3840 || height > 2160) return;
    const size_t scanline = (size_t)width * 4;
    if (stride < scanline) return;
    pthread_mutex_lock(&r->state);
    if (!r->stop && reserve(&r->pixels, &r->capacity, scanline * height)) {
        for (uint32_t y = 0; y < height; ++y)
            memcpy(r->pixels + (size_t)y * scanline, rgbx + (size_t)y * stride, scanline);
        r->width = width;
        r->height = height;
        r->pending = true;
        pthread_cond_signal(&r->changed);
    }
    pthread_mutex_unlock(&r->state);
}
