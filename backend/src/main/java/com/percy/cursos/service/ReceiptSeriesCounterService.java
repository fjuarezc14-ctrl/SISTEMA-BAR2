package com.percy.cursos.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.percy.cursos.model.ReceiptSeriesCounter;
import com.percy.cursos.repository.ReceiptSeriesCounterRepository;
import com.percy.cursos.repository.VentaRepository;

/**
 * Generador serializado de correlativos fiscales por serie (B001, F001, T001).
 * En PostgreSQL usa bloqueo por serie + transacción REQUIRES_NEW + @Version para evitar
 * colisiones entre cobros concurrentes de Multicaja.
 */
@Service
public class ReceiptSeriesCounterService {

    private final ConcurrentHashMap<String, ReentrantLock> seriesLocks = new ConcurrentHashMap<>();
    private final ReceiptSeriesCounterRepository counterRepository;
    private final VentaRepository ventaRepository;
    private final TransactionTemplate txTemplate;

    public ReceiptSeriesCounterService(
            ReceiptSeriesCounterRepository counterRepository,
            VentaRepository ventaRepository,
            PlatformTransactionManager transactionManager) {
        this.counterRepository = counterRepository;
        this.ventaRepository = ventaRepository;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Reserva y retorna el siguiente número correlativo de 8 dígitos para la serie indicada.
     * Si la serie aún no tiene contador persistido, parte del máximo existente en `ventas`.
     */
    public String nextFormattedNumber(String rawSerie) {
        String serie = normalizeSeries(rawSerie);
        ReentrantLock lock = seriesLocks.computeIfAbsent(serie, s -> new ReentrantLock(true));
        lock.lock();
        try {
            return formatReservedNumber(serie);
        } finally {
            lock.unlock();
        }
    }

    private String formatReservedNumber(String serie) {
        Integer allocated = txTemplate.execute(status -> allocateNext(serie));
        return String.format("%08d", allocated != null ? allocated : 1);
    }

    // Los comprobantes emitidos en lote revierten sus correlativos si falla la rendición.
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextFormattedNumberInTransaction(String rawSerie) {
        return String.format("%08d", allocateNext(normalizeSeries(rawSerie)));
    }

    private int allocateNext(String serie) {
        Integer maxExisting = ventaRepository.findUltimoCorrelativo(serie);
        int baseline = maxExisting != null ? maxExisting : 0;

        // QA-023: Inicialización concurrente atómica cuando la serie todavía no existe y bloqueo pesimista FOR UPDATE
        counterRepository.ensureSeriesRow(serie, baseline);
        ReceiptSeriesCounter counter = counterRepository.findBySeriesForUpdate(serie)
                .orElseThrow(() -> new IllegalStateException("No se pudo bloquear el contador de serie " + serie));

        int current = Math.max(counter.getLastNumber() != null ? counter.getLastNumber() : 0, baseline);
        int allocated = current + 1;
        counter.setLastNumber(allocated);
        counterRepository.saveAndFlush(counter);
        return allocated;
    }

    private String normalizeSeries(String rawSerie) {
        return (rawSerie == null || rawSerie.isBlank()) ? "B001" : rawSerie.trim().toUpperCase();
    }
}
