package com.percy.cursos.service;

import java.sql.Connection;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import javax.sql.DataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.percy.cursos.model.ReceiptSeriesCounter;
import com.percy.cursos.repository.ReceiptSeriesCounterRepository;
import com.percy.cursos.repository.VentaRepository;

/**
 * Generador serializado de correlativos fiscales por serie (B001, F001, T001).
 * En PostgreSQL usa bloqueo por serie + transacción REQUIRES_NEW + @Version para evitar
 * colisiones entre cobros concurrentes de Multicaja. En SQLite (escritor único) participa
 * en la transacción actual para evitar SQLITE_BUSY manteniendo la unicidad del correlativo.
 */
@Service
public class ReceiptSeriesCounterService {

    private final ConcurrentHashMap<String, ReentrantLock> seriesLocks = new ConcurrentHashMap<>();
    private final ReceiptSeriesCounterRepository counterRepository;
    private final VentaRepository ventaRepository;
    private final TransactionTemplate txTemplate;
    private final boolean useSeparateTx;

    public ReceiptSeriesCounterService(
            ReceiptSeriesCounterRepository counterRepository,
            VentaRepository ventaRepository,
            PlatformTransactionManager transactionManager,
            DataSource dataSource) {
        this.counterRepository = counterRepository;
        this.ventaRepository = ventaRepository;
        this.useSeparateTx = !isSqlite(dataSource);
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setPropagationBehavior(this.useSeparateTx
                ? TransactionDefinition.PROPAGATION_REQUIRES_NEW
                : TransactionDefinition.PROPAGATION_REQUIRED);
    }

    /**
     * Reserva y retorna el siguiente número correlativo de 8 dígitos para la serie indicada.
     * Si la serie aún no tiene contador persistido, parte del máximo existente en `ventas`.
     */
    public String nextFormattedNumber(String rawSerie) {
        String serie = (rawSerie == null || rawSerie.isBlank()) ? "B001" : rawSerie.trim().toUpperCase();
        if (!useSeparateTx) {
            return String.format("%08d", allocateNext(serie));
        }
        ReentrantLock lock = seriesLocks.computeIfAbsent(serie, s -> new ReentrantLock(true));
        lock.lock();
        try {
            return String.format("%08d", allocateNext(serie));
        } finally {
            lock.unlock();
        }
    }

    private int allocateNext(String serie) {
        Integer next = txTemplate.execute(status -> {
            Integer maxExisting = ventaRepository.findUltimoCorrelativo(serie);
            int baseline = maxExisting != null ? maxExisting : 0;

            ReceiptSeriesCounter counter = counterRepository.findById(serie)
                    .orElseGet(() -> new ReceiptSeriesCounter(serie, baseline));

            int current = Math.max(counter.getLastNumber() != null ? counter.getLastNumber() : 0, baseline);
            int allocated = current + 1;
            counter.setLastNumber(allocated);
            counterRepository.saveAndFlush(counter);
            return allocated;
        });
        return next != null ? next : 1;
    }

    private static boolean isSqlite(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("sqlite");
        } catch (Exception ex) {
            return false;
        }
    }
}
