package io.github.arfathabbas.trading.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OrderBookTest {

    private final List<Trade> trades = new ArrayList<>();
    private final OrderBook book = new OrderBook("NOVA", trades::add);

    @Nested
    class LimitOrders {

        @Test
        void ordersThatDoNotCrossWaitInTheBook() {
            assertThat(book.submitLimit(1, Side.BUY, 990, 10)).isEqualTo(10);
            assertThat(book.submitLimit(2, Side.SELL, 1010, 5)).isEqualTo(5);

            assertThat(trades).isEmpty();
            assertThat(book.bestBidCents()).isEqualTo(990);
            assertThat(book.bestAskCents()).isEqualTo(1010);
            assertThat(book.quantityAt(Side.BUY, 990)).isEqualTo(10);
            assertThat(book.quantityAt(Side.SELL, 1010)).isEqualTo(5);
            assertThat(book.orderCount()).isEqualTo(2);
        }

        @Test
        void crossingOrderTradesAtTheWaitingOrdersPrice() {
            book.submitLimit(1, Side.SELL, 1000, 10);

            assertThat(book.submitLimit(2, Side.BUY, 1050, 10)).isZero();

            assertThat(trades).containsExactly(new Trade(1, 2, 1, 1000, 10));
            assertThat(book.depth(Side.SELL)).isZero();
            assertThat(book.depth(Side.BUY)).isZero();
            assertThat(book.orderCount()).isZero();
        }

        @Test
        void partlyFilledOrderLeavesTheRestWaiting() {
            book.submitLimit(1, Side.SELL, 1000, 4);

            assertThat(book.submitLimit(2, Side.BUY, 1000, 10)).isEqualTo(6);

            assertThat(trades).containsExactly(new Trade(1, 2, 1, 1000, 4));
            assertThat(book.bestBidCents()).isEqualTo(1000);
            assertThat(book.remainingQuantity(2)).isEqualTo(6);
        }

        @Test
        void partlyFilledWaitingOrderKeepsItsRemainderAndPlaceInTheQueue() {
            book.submitLimit(1, Side.BUY, 1000, 10);
            book.submitLimit(2, Side.BUY, 1000, 10);

            book.submitLimit(3, Side.SELL, 1000, 3);
            book.submitLimit(4, Side.SELL, 1000, 8);

            assertThat(trades).containsExactly(
                    new Trade(1, 1, 3, 1000, 3),
                    new Trade(2, 1, 4, 1000, 7),
                    new Trade(3, 2, 4, 1000, 1));
            assertThat(book.quantityAt(Side.BUY, 1000)).isEqualTo(9);
        }

        @Test
        void largeOrderWalksThroughSeveralPricesBestFirst() {
            book.submitLimit(1, Side.SELL, 1020, 5);
            book.submitLimit(2, Side.SELL, 1000, 5);
            book.submitLimit(3, Side.SELL, 1010, 5);

            assertThat(book.submitLimit(4, Side.BUY, 1015, 12)).isEqualTo(2);

            assertThat(trades).containsExactly(
                    new Trade(1, 4, 2, 1000, 5),
                    new Trade(2, 4, 3, 1010, 5));
            assertThat(book.bestAskCents()).isEqualTo(1020);
            assertThat(book.quantityAt(Side.BUY, 1015)).isEqualTo(2);
        }

        @Test
        void sellOrderMatchesHighestBuyFirst() {
            book.submitLimit(1, Side.BUY, 990, 5);
            book.submitLimit(2, Side.BUY, 1000, 5);

            book.submitLimit(3, Side.SELL, 990, 5);

            assertThat(trades).containsExactly(new Trade(1, 2, 3, 1000, 5));
            assertThat(book.bestBidCents()).isEqualTo(990);
        }
    }

    @Nested
    class MarketOrders {

        @Test
        void marketBuyWalksTheBookAtEachWaitingPrice() {
            book.submitLimit(1, Side.SELL, 1000, 5);
            book.submitLimit(2, Side.SELL, 1010, 5);
            book.submitLimit(3, Side.SELL, 1500, 5);

            assertThat(book.submitMarket(4, Side.BUY, 12)).isZero();

            assertThat(trades).containsExactly(
                    new Trade(1, 4, 1, 1000, 5),
                    new Trade(2, 4, 2, 1010, 5),
                    new Trade(3, 4, 3, 1500, 2));
            assertThat(book.remainingQuantity(3)).isEqualTo(3);
        }

        @Test
        void marketSellTakesTheHighestBuysFirst() {
            book.submitLimit(1, Side.BUY, 990, 5);
            book.submitLimit(2, Side.BUY, 1000, 5);

            book.submitMarket(3, Side.SELL, 7);

            assertThat(trades).containsExactly(
                    new Trade(1, 2, 3, 1000, 5),
                    new Trade(2, 1, 3, 990, 2));
        }

        @Test
        void unfilledPartOfAMarketOrderIsCancelledNotLeftWaiting() {
            book.submitLimit(1, Side.SELL, 1000, 4);

            assertThat(book.submitMarket(2, Side.BUY, 10)).isEqualTo(6);

            assertThat(book.depth(Side.BUY)).isZero();
            assertThat(book.orderCount()).isZero();
        }

        @Test
        void marketOrderIntoAnEmptyBookFillsNothing() {
            assertThat(book.submitMarket(1, Side.SELL, 10)).isEqualTo(10);
            assertThat(trades).isEmpty();
            assertThat(book.orderCount()).isZero();
        }
    }

    @Nested
    class Cancels {

        @Test
        void cancelRemovesTheOrderAndItsQuantity() {
            book.submitLimit(1, Side.BUY, 1000, 5);
            book.submitLimit(2, Side.BUY, 1000, 7);

            assertThat(book.cancel(1)).isTrue();

            assertThat(book.quantityAt(Side.BUY, 1000)).isEqualTo(7);
            assertThat(book.remainingQuantity(1)).isZero();
            assertThat(book.orderCount()).isEqualTo(1);
        }

        @Test
        void cancellingTheLastOrderAtAPriceRemovesThePrice() {
            book.submitLimit(1, Side.SELL, 1010, 5);
            book.submitLimit(2, Side.SELL, 1020, 5);

            book.cancel(1);

            assertThat(book.bestAskCents()).isEqualTo(1020);
            assertThat(book.depth(Side.SELL)).isEqualTo(1);
        }

        @Test
        void cancelledOrderNoLongerTradesAndOthersKeepTheirTurn() {
            book.submitLimit(1, Side.BUY, 1000, 5);
            book.submitLimit(2, Side.BUY, 1000, 5);
            book.submitLimit(3, Side.BUY, 1000, 5);

            book.cancel(2);
            book.submitLimit(4, Side.SELL, 1000, 8);

            assertThat(trades).containsExactly(
                    new Trade(1, 1, 4, 1000, 5),
                    new Trade(2, 3, 4, 1000, 3));
        }

        @Test
        void cancellingWhatIsLeftOfAPartlyFilledOrder() {
            book.submitLimit(1, Side.SELL, 1000, 10);
            book.submitLimit(2, Side.BUY, 1000, 4);

            assertThat(book.cancel(1)).isTrue();

            assertThat(book.depth(Side.SELL)).isZero();
        }

        @Test
        void cancellingUnknownOrFilledOrdersReturnsFalse() {
            book.submitLimit(1, Side.SELL, 1000, 5);
            book.submitLimit(2, Side.BUY, 1000, 5);

            assertThat(book.cancel(1)).isFalse();
            assertThat(book.cancel(99)).isFalse();
        }

        @Test
        void cancelledIdCanBeReused() {
            book.submitLimit(1, Side.BUY, 1000, 5);
            book.cancel(1);

            assertThat(book.submitLimit(1, Side.BUY, 1000, 5)).isEqualTo(5);
        }
    }

    @Nested
    class Depth {

        @Test
        void topLevelsListTheBestPricesWithTotalsAndOrderCounts() {
            book.submitLimit(1, Side.BUY, 990, 5);
            book.submitLimit(2, Side.BUY, 1000, 3);
            book.submitLimit(3, Side.BUY, 1000, 4);
            book.submitLimit(4, Side.BUY, 980, 1);
            book.submitLimit(5, Side.SELL, 1010, 2);

            assertThat(book.topLevels(Side.BUY, 2)).containsExactly(
                    new DepthLevel(1000, 7, 2),
                    new DepthLevel(990, 5, 1));
            assertThat(book.topLevels(Side.SELL, 5)).containsExactly(new DepthLevel(1010, 2, 1));
        }

        @Test
        void emptySideHasNoLevels() {
            assertThat(book.topLevels(Side.SELL, 5)).isEmpty();
        }
    }

    @Nested
    class Validation {

        @Test
        void rejectsNonPositivePriceOrQuantity() {
            assertThatIllegalArgumentException().isThrownBy(() -> book.submitLimit(1, Side.BUY, 0, 10));
            assertThatIllegalArgumentException().isThrownBy(() -> book.submitLimit(1, Side.BUY, 1000, 0));
            assertThatIllegalArgumentException().isThrownBy(() -> book.submitMarket(1, Side.BUY, -1));
        }

        @Test
        void rejectsAnIdThatIsAlreadyWaiting() {
            book.submitLimit(1, Side.BUY, 1000, 5);

            assertThatIllegalArgumentException().isThrownBy(() -> book.submitLimit(1, Side.SELL, 2000, 5));
            assertThatIllegalArgumentException().isThrownBy(() -> book.submitMarket(1, Side.SELL, 5));
        }

        @Test
        void emptyBookReportsZeros() {
            assertThat(book.bestBidCents()).isZero();
            assertThat(book.bestAskCents()).isZero();
            assertThat(book.quantityAt(Side.BUY, 1000)).isZero();
            assertThat(book.symbol()).isEqualTo("NOVA");
        }
    }
}
