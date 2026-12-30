package io.github.arfathabbas.trading.engine;

/**
 * All waiting orders at one price on one side, oldest first, as a doubly linked list.
 * Adding to the back, taking from the front and removing any order are all constant time.
 */
final class PriceLevel {

    final long priceCents;
    RestingOrder head;
    RestingOrder tail;
    long totalQuantity;
    int orderCount;

    PriceLevel(long priceCents) {
        this.priceCents = priceCents;
    }

    boolean isEmpty() {
        return head == null;
    }

    void append(RestingOrder order) {
        order.level = this;
        order.previous = tail;
        order.next = null;
        if (tail == null) {
            head = order;
        } else {
            tail.next = order;
        }
        tail = order;
        totalQuantity += order.remaining;
        orderCount++;
    }

    /** Takes the order out of the queue. Its remaining quantity no longer counts towards the level. */
    void remove(RestingOrder order) {
        if (order.previous == null) {
            head = order.next;
        } else {
            order.previous.next = order.next;
        }
        if (order.next == null) {
            tail = order.previous;
        } else {
            order.next.previous = order.previous;
        }
        totalQuantity -= order.remaining;
        orderCount--;
        order.level = null;
        order.previous = null;
        order.next = null;
    }

    /** Records that {@code quantity} of an order in this level has traded. */
    void reduce(long quantity) {
        totalQuantity -= quantity;
    }
}
