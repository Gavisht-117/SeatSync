package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

/**
 * The card was charged but the booking could not be committed, so the charge was compensated.
 * The message always states truthfully whether the money has been returned.
 */
public class CheckoutRolledBackException extends TicketingException {

    private CheckoutRolledBackException(HttpStatus status, String code, String message) {
        super(status, code, message);
    }

    /** Another customer's booking won the seat; the refund went through. */
    public static CheckoutRolledBackException seatTakenRefunded(String amount, String txnRef) {
        return new CheckoutRolledBackException(HttpStatus.CONFLICT, "SEAT_TAKEN_REFUNDED",
                "One of your seats was sold to another customer while your payment was being "
                        + "processed. Nothing was booked and your payment of " + amount + " ("
                        + txnRef + ") has been refunded in full. Please choose different seats.");
    }

    /** The commit failed for an infrastructure reason; the refund went through. */
    public static CheckoutRolledBackException failedRefunded(String amount, String txnRef) {
        return new CheckoutRolledBackException(HttpStatus.SERVICE_UNAVAILABLE, "BOOKING_FAILED_REFUNDED",
                "We could not confirm your booking. Your payment of " + amount + " (" + txnRef
                        + ") has been refunded in full. Please try again.");
    }

    /** The commit failed and the automatic refund also failed: never claim the money is back. */
    public static CheckoutRolledBackException refundPending(String amount, String txnRef) {
        return new CheckoutRolledBackException(HttpStatus.SERVICE_UNAVAILABLE, "REFUND_PENDING",
                "We could not confirm your booking and the automatic refund did not go through. "
                        + "Your payment of " + amount + " (" + txnRef + ") has been flagged for a "
                        + "manual refund. Quote this reference if you contact us.");
    }
}
