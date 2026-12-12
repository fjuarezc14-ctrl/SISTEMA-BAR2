package com.percy.cursos.service;

import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationPolicy;
import java.util.List;

public interface PaymentGateway {
    record Destination(String channel, String holder, String number, String bank, String qrImageUrl) {}
    List<Destination> destinations(ReservationPolicy policy);
    void requestRefund(Reservation reservation);
}
