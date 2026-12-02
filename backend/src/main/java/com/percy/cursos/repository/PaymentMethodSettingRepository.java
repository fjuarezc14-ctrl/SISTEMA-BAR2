package com.percy.cursos.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.DigitalPaymentChannel;
import com.percy.cursos.model.PaymentMethodSetting;

@Repository
public interface PaymentMethodSettingRepository extends JpaRepository<PaymentMethodSetting, Integer> {

    Optional<PaymentMethodSetting> findByChannel(DigitalPaymentChannel channel);

    List<PaymentMethodSetting> findAllByOrderByChannelAsc();
}
