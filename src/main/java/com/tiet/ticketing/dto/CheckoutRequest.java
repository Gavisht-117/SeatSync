package com.tiet.ticketing.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Checkout payload. The card number is a simulated test value; only the last four digits are kept.
 */
public record CheckoutRequest(
        @NotBlank(message = "Name is required")
        @Size(max = 80)
        String customerName,

        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email address")
        @Size(max = 120)
        String customerEmail,

        @NotBlank(message = "Card number is required")
        @Pattern(regexp = "\\d{16}", message = "Card number must be 16 digits")
        String cardNumber,

        @NotBlank(message = "CVV is required")
        @Pattern(regexp = "\\d{3}", message = "CVV must be 3 digits")
        String cvv) {
}
