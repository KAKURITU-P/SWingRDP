/* SPDX-License-Identifier: Apache-2.0 */
#ifndef SWINGRDP_INPUT_QUEUE_H
#define SWINGRDP_INPUT_QUEUE_H

#include <stdbool.h>
#include <stdint.h>

enum { MSG_KEY, MSG_MOVE, MSG_WHEEL, MSG_BTN, MSG_UNICODE, MSG_RELEASE_ALL };
enum { INPUT_QUEUE_CAPACITY = 256 };

typedef struct {
    uint8_t type;
    uint8_t flags; /* bit 0: down, bit 1: extended */
    uint16_t a;
    uint16_t b;
} InputMsg;

typedef struct {
    InputMsg events[INPUT_QUEUE_CAPACITY];
    unsigned int head;
    unsigned int size;
    bool releasePending;
} InputQueue;

/* Call under the session queue lock. */
static inline void sw_input_reset(InputQueue* queue)
{
    queue->head = 0;
    queue->size = 0;
    queue->releasePending = true;
}

/* Overflow prioritizes a consistent pressed state. */
static inline void sw_input_push(InputQueue* queue, InputMsg event)
{
    if (queue->size == INPUT_QUEUE_CAPACITY) {
        if (event.type == MSG_MOVE || event.type == MSG_WHEEL)
            return;
        sw_input_reset(queue);
        return;
    }
    unsigned int tail = (queue->head + queue->size) % INPUT_QUEUE_CAPACITY;
    queue->events[tail] = event;
    ++queue->size;
}

static inline bool sw_input_pop(InputQueue* queue, InputMsg* event)
{
    if (queue->releasePending) {
        queue->releasePending = false;
        *event = (InputMsg){ .type = MSG_RELEASE_ALL };
        return true;
    }
    if (queue->size == 0)
        return false;
    *event = queue->events[queue->head];
    queue->head = (queue->head + 1) % INPUT_QUEUE_CAPACITY;
    --queue->size;
    return true;
}

#endif
