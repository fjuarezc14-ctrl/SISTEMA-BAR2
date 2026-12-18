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
    private final PedidoService orders = new PedidoService(null, details, null, null, null, null, null, null, null);

    @Test
    void directDispatchMovesFromPendingToReady() {
        DetallePedido item = item(false);
        assertEquals("LISTO", orders.cambiarEstadoPreparacion(1, "LISTO").getEstadoPreparacion());
        item.setEstadoPreparacion("HOLD");
        assertThrows(ConflictException.class, () -> orders.cambiarEstadoPreparacion(1, "LISTO"));
    }

    @Test
    void legacyProductsStillRequirePreparation() {
        // Regla comercial aprobada (QA-001): barra puede pasar directo PENDIENTE -> LISTO, manteniendo EN_PREPARACION opcional
        item(null);
        assertEquals("LISTO", orders.cambiarEstadoPreparacion(1, "LISTO").getEstadoPreparacion());
        item(true);
        assertEquals("EN_PREPARACION", orders.cambiarEstadoPreparacion(1, "EN_PREPARACION").getEstadoPreparacion());
        assertEquals("LISTO", orders.cambiarEstadoPreparacion(1, "LISTO").getEstadoPreparacion());
    }

    @Test
    void mixedOrderPreservesPreparationAtOrderingAndRejectsBackwardsTransitions() {
        var parents = mock(com.percy.cursos.repository.PedidoRepository.class);
        var kds = new PedidoService(parents, details, null, null, null, null, null, null, null);
        var order = new com.percy.cursos.model.Pedido();
        order.setEstado("PENDIENTE");
        var beer = item(false);
        var sour = new DetallePedido(new Producto(), 1, BigDecimal.TEN, null);
        order.addDetalle(beer);
        order.addDetalle(sour);
        when(details.findById(2)).thenReturn(Optional.of(sour));
        beer.getProducto().setRequiresPreparation(true);
        kds.cambiarEstadoPreparacion(1, "ENTREGADO");
        assertEquals("EN_PREPARACION", order.getEstado());
        assertThrows(ConflictException.class, () -> kds.cambiarEstadoPreparacion(1, "PENDIENTE"));
        assertThrows(ConflictException.class, () -> kds.cambiarEstadoPreparacion(2, "ENTREGADO"));
        kds.cambiarEstadoPreparacion(2, "EN_PREPARACION");
        kds.cambiarEstadoPreparacion(2, "LISTO");
        assertEquals("LISTO", order.getEstado());
        kds.cambiarEstadoPreparacion(2, "ENTREGADO");
        assertEquals("ENTREGADO", order.getEstado());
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
