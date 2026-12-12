/* SPDX-License-Identifier: Apache-2.0 */
#ifndef SWINGRDP_SURFACE_RENDERER_H
#define SWINGRDP_SURFACE_RENDERER_H

#include <android/native_window.h>
#include <stddef.h>
#include <stdint.h>

typedef struct SurfaceRenderer SurfaceRenderer;

SurfaceRenderer* surface_renderer_new(void);
void surface_renderer_retain(SurfaceRenderer* renderer);
void surface_renderer_release(SurfaceRenderer* renderer);
void surface_renderer_stop(SurfaceRenderer* renderer);
void surface_renderer_set_window(SurfaceRenderer* renderer, ANativeWindow* window);
void surface_renderer_frame(SurfaceRenderer* renderer, const uint8_t* rgbx,
                            uint32_t width, uint32_t height, size_t stride);

#endif
