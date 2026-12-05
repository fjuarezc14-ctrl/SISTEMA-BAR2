package com.percy.cursos.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import com.percy.cursos.model.WaiterShift;

public record WaiterShiftResponse(Shift shift, List<Order> orders, Sales sales) {
    public record Sales(long count, BigDecimal total, Map<String, BigDecimal> byMethod, BigDecimal mixedTotal) {
        public static Sales empty() { return new Sales(0, BigDecimal.ZERO, Map.of(), BigDecimal.ZERO); }
    }
    public record Shift(Integer id, WaiterShift.Status status, LocalDateTime openedAt, LocalDateTime closedAt,
            BigDecimal openingFloat, BigDecimal countedCash, BigDecimal difference) {
        public static Shift from(WaiterShift shift) {
            boolean open = shift.getStatus() == WaiterShift.Status.OPEN;
            return new Shift(shift.getId(), shift.getStatus(), shift.getOpenedAt(), shift.getClosedAt(),
                    shift.getOpeningFloat(), open ? null : shift.getCountedCash(), open ? null : shift.getDifference());
        }
    }

    public record Pending(Integer id, String waiterName, LocalDateTime closedAt,
            BigDecimal countedCash, BigDecimal difference) {
        public static Pending from(WaiterShift shift) {
            return new Pending(shift.getId(), shift.getWaiter().getNombreCompleto(), shift.getClosedAt(),
                    shift.getCountedCash(), shift.getDifference());
        }
    }

    public record Order(Integer orderId, String tableNumber, LocalDateTime collectedAt) {}
}
