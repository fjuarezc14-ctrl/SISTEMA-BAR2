package com.percy.cursos.service;

import com.percy.cursos.model.Reservation;
import com.percy.cursos.model.ReservationPaymentStatus;
import com.percy.cursos.model.ReservationPolicy;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "payment.provider", havingValue = "manual", matchIfMissing = true)
public class ManualPaymentGateway implements PaymentGateway {
    private final PaymentMethodSettingService methods;

    public ManualPaymentGateway(PaymentMethodSettingService methods) {
        this.methods = methods;
    }

    public List<Destination> destinations(ReservationPolicy policy) {
        List<Destination> result = new ArrayList<>();
        for (var m : methods.reservationMethods()) {
            result.add(new Destination(m.channel(), m.holderName(), m.phoneNumber(), null, m.qrImageUrl()));
        }
        if (policy.getBankAccount() != null) {
            result.add(new Destination("BANK", policy.getAccountHolder(), policy.getBankAccount(),
                    policy.getBankName(), null));
        }
        return result;
    }

    public void requestRefund(Reservation reservation) {
        // La transferencia se realiza fuera del sistema. Debe registrarla el administrador.
        reservation.setPaymentStatus(ReservationPaymentStatus.REFUND_PENDING);
    }
}
