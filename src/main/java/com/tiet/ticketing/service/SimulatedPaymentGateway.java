package com.tiet.ticketing.service;

import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.exception.PaymentDeclinedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Offline stand-in for a real card processor. It sleeps for a configurable latency so the demo
 * shows a genuine "payment in progress" window during which the seat hold must survive, and it
 * declines well-known test card numbers so error handling can be demonstrated. The Luhn checksum
 * is verified first, exactly as a real gateway would, so the decline triggers below are
 * Luhn-valid numbers:
 * <table>
 *   <caption>Test cards</caption>
 *   <tr><th>Number</th><th>Outcome</th></tr>
 *   <tr><td>4539 5787 6362 1486</td><td>captured</td></tr>
 *   <tr><td>4539 1111 1111 0000</td><td>declined - insufficient funds (any Luhn-valid number ending 0000)</td></tr>
 *   <tr><td>4539 1111 1115 1111</td><td>declined - card expired (any Luhn-valid number ending 1111)</td></tr>
 *   <tr><td>1234 5678 1234 5678</td><td>declined - failed the Luhn check</td></tr>
 * </table>
 * No real card data is ever accepted or stored.
 */
@Service
public class SimulatedPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPaymentGateway.class);

    private final TicketingProperties props;

    public SimulatedPaymentGateway(TicketingProperties props) {
        this.props = props;
    }

    @Override
    public String charge(String cardNumber, String cvv, BigDecimal amount) {
        sleepLikeAGateway();

        if (!passesLuhn(cardNumber)) {
            throw new PaymentDeclinedException("card number failed the Luhn check");
        }
        if (cardNumber.endsWith("0000")) {
            throw new PaymentDeclinedException("insufficient funds");
        }
        if (cardNumber.endsWith("1111")) {
            throw new PaymentDeclinedException("card expired");
        }

        String txnRef = "TXN-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        log.info("Captured {} on card ****{} -> {}", amount, last4(cardNumber), txnRef);
        return txnRef;
    }

    @Override
    public void refund(String transactionRef, BigDecimal amount) {
        log.warn("Refunded {} in full for {}", amount, transactionRef);
    }

    private void sleepLikeAGateway() {
        try {
            Thread.sleep(props.getPaymentLatency().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PaymentDeclinedException("payment interrupted");
        }
    }

    /** Standard Luhn checksum used by every card network. */
    static boolean passesLuhn(String number) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = number.length() - 1; i >= 0; i--) {
            char c = number.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
            int digit = c - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    static String last4(String cardNumber) {
        return cardNumber.substring(Math.max(0, cardNumber.length() - 4));
    }
}
