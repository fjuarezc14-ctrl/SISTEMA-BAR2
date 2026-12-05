package com.percy.cursos.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Producto;
import com.percy.cursos.repository.DetallePedidoRepository;

class PedidoPreparationTest {
    private final DetallePedidoRepository details = mock(DetallePedidoRepository.class);
    private final PedidoService orders = new PedidoService(null, details, null, null, null, null, null, null);

    @Test
    void directDispatchMovesFromPendingToReady() {
        DetallePedido item = item(false);
        assertEquals("LISTO", orders.cambiarEstadoPreparacion(1, "LISTO").getEstadoPreparacion());
        item.setEstadoPreparacion("HOLD");
        assertThrows(ConflictException.class, () -> orders.cambiarEstadoPreparacion(1, "LISTO"));
    }

    @Test
    void legacyProductsStillRequirePreparation() {
        item(null);
        assertThrows(ConflictException.class, () -> orders.cambiarEstadoPreparacion(1, "LISTO"));
        assertEquals("EN_PREPARACION", orders.cambiarEstadoPreparacion(1, "EN_PREPARACION").getEstadoPreparacion());
        assertEquals("LISTO", orders.cambiarEstadoPreparacion(1, "LISTO").getEstadoPreparacion());
    }

    private DetallePedido item(Boolean requiresPreparation) {
        Producto product = new Producto();
        product.setRequiresPreparation(requiresPreparation);
        DetallePedido item = new DetallePedido(product, 1, BigDecimal.TEN, null);
        when(details.findById(1)).thenReturn(Optional.of(item));
        when(details.save(item)).thenReturn(item);
        return item;
    }
}
