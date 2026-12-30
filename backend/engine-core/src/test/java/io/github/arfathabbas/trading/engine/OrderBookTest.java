package io.github.arfathabbas.trading.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrderBookTest {

    private final OrderBook book = new OrderBook("NOVA");

    @Test
    void ordersThatDoNotCrossWaitInTheBook() {
        assertThat(book.submitLimit(1, Side.BUY, 990, 10)).isEmpty();
        assertThat(book.submitLimit(2, Side.SELL, 1010, 5)).isEmpty();

        assertThat(book.bestBidCents()).isEqualTo(990);
        assertThat(book.bestAskCents()).isEqualTo(1010);
        assertThat(book.quantityAt(Side.BUY, 990)).isEqualTo(10);
        assertThat(book.quantityAt(Side.SELL, 1010)).isEqualTo(5);
    }

    @Test
    void crossingOrderTradesAtTheWaitingOrdersPrice() {
        book.submitLimit(1, Side.SELL, 1000, 10);

        List<Trade> trades = book.submitLimit(2, Side.BUY, 1050, 10);

        assertThat(trades).containsExactly(new Trade(1, 2, 1, 1000, 10));
        assertThat(book.depth(Side.SELL)).isZero();
        assertThat(book.depth(Side.BUY)).isZero();
    }

    @Test
    void partlyFilledOrderLeavesTheRestWaiting() {
        book.submitLimit(1, Side.SELL, 1000, 4);

        List<Trade> trades = book.submitLimit(2, Side.BUY, 1000, 10);

        assertThat(trades).containsExactly(new Trade(1, 2, 1, 1000, 4));
        assertThat(book.bestBidCents()).isEqualTo(1000);
        assertThat(book.quantityAt(Side.BUY, 1000)).isEqualTo(6);
    }

    @Test
    void partlyFilledWaitingOrderKeepsItsRemainder() {
        book.submitLimit(1, Side.BUY, 1000, 10);

        book.submitLimit(2, Side.SELL, 1000, 3);

        assertThat(book.quantityAt(Side.BUY, 1000)).isEqualTo(7);
    }

    @Test
    void largeOrderWalksThroughSeveralPricesBestFirst() {
        book.submitLimit(1, Side.SELL, 1020, 5);
        book.submitLimit(2, Side.SELL, 1000, 5);
        book.submitLimit(3, Side.SELL, 1010, 5);

        List<Trade> trades = book.submitLimit(4, Side.BUY, 1015, 12);

        assertThat(trades).containsExactly(
                new Trade(1, 4, 2, 1000, 5),
                new Trade(2, 4, 3, 1010, 5));
        assertThat(book.bestAskCents()).isEqualTo(1020);
        assertThat(book.quantityAt(Side.BUY, 1015)).isEqualTo(2);
    }

    @Test
    void ordersAtTheSamePriceFillOldestFirst() {
        book.submitLimit(1, Side.BUY, 1000, 5);
        book.submitLimit(2, Side.BUY, 1000, 5);

        List<Trade> trades = book.submitLimit(3, Side.SELL, 990, 7);

        assertThat(trades).containsExactly(
                new Trade(1, 1, 3, 1000, 5),
                new Trade(2, 2, 3, 1000, 2));
        assertThat(book.quantityAt(Side.BUY, 1000)).isEqualTo(3);
    }

    @Test
    void sellOrderMatchesHighestBuyFirst() {
        book.submitLimit(1, Side.BUY, 990, 5);
        book.submitLimit(2, Side.BUY, 1000, 5);

        List<Trade> trades = book.submitLimit(3, Side.SELL, 990, 5);

        assertThat(trades).containsExactly(new Trade(1, 2, 3, 1000, 5));
        assertThat(book.bestBidCents()).isEqualTo(990);
    }

    @Test
    void emptyBookReportsZeroPrices() {
        assertThat(book.bestBidCents()).isZero();
        assertThat(book.bestAskCents()).isZero();
        assertThat(book.quantityAt(Side.BUY, 1000)).isZero();
        assertThat(book.symbol()).isEqualTo("NOVA");
    }

    @Test
    void rejectsNonPositivePriceOrQuantity() {
        assertThatIllegalArgumentException().isThrownBy(() -> book.submitLimit(1, Side.BUY, 0, 10));
        assertThatIllegalArgumentException().isThrownBy(() -> book.submitLimit(1, Side.BUY, 1000, 0));
    }
}
