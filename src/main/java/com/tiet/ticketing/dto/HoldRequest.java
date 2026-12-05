package com.tiet.ticketing.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record HoldRequest(
        @NotEmpty(message = "Select at least one seat")
        @Size(max = 12, message = "Too many seats in one request")
        List<Long> seatIds) {
}
