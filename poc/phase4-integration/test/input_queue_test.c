/* SPDX-License-Identifier: Apache-2.0 */
#include <assert.h>
#include <stdio.h>
#include "../native/input_queue.h"

int main(void)
{
    InputQueue queue = { 0 };
    InputMsg event;
    assert(!sw_input_pop(&queue, &event));

    for (unsigned int i = 0; i < INPUT_QUEUE_CAPACITY; ++i)
        sw_input_push(&queue, (InputMsg){ MSG_KEY, 1, i, 0 });
    sw_input_push(&queue, (InputMsg){ MSG_MOVE, 0, 20, 30 });
    sw_input_push(&queue, (InputMsg){ MSG_WHEEL, 0, 1, 0 });
    assert(queue.size == INPUT_QUEUE_CAPACITY);
    for (unsigned int i = 0; i < INPUT_QUEUE_CAPACITY; ++i) {
        assert(sw_input_pop(&queue, &event));
        assert(event.type == MSG_KEY && event.a == i);
    }

    for (unsigned int i = 0; i < INPUT_QUEUE_CAPACITY; ++i)
        sw_input_push(&queue, (InputMsg){ MSG_MOVE, 0, i, 0 });
    sw_input_push(&queue, (InputMsg){ MSG_BTN, 0, 1, 0 });
    sw_input_push(&queue, (InputMsg){ MSG_KEY, 1, 31, 0 });
    assert(queue.size == 1);
    assert(sw_input_pop(&queue, &event) && event.type == MSG_RELEASE_ALL);
    assert(sw_input_pop(&queue, &event) && event.type == MSG_KEY && event.a == 31);
    assert(!sw_input_pop(&queue, &event));
    sw_input_push(&queue, (InputMsg){ MSG_KEY, 1, 44, 0 });
    sw_input_reset(&queue);
    sw_input_push(&queue, (InputMsg){ MSG_KEY, 1, 32, 0 });
    assert(sw_input_pop(&queue, &event) && event.type == MSG_RELEASE_ALL);
    assert(sw_input_pop(&queue, &event) && event.type == MSG_KEY && event.a == 32);
    assert(!sw_input_pop(&queue, &event));
    puts("FIFO, capacity, motion drop, reset barrier and post-switch delivery verified");
    return 0;
}
