package com.tiet.ticketing.dto;

import java.math.BigDecimal;
import java.util.List;

public record HoldResponse(boolean success, List<SeatView> holds, long secondsLeft,
                           BigDecimal total, List<String> conflicts, String message) {
}
