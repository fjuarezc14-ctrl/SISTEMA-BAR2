package com.percy.cursos.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.MesaDTO;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.DetallePedido;
import com.percy.cursos.model.Mesa;
import com.percy.cursos.model.Pedido;
import com.percy.cursos.model.TableSessionStatus;
import com.percy.cursos.repository.MesaRepository;
import com.percy.cursos.repository.PedidoRepository;
import com.percy.cursos.repository.QrOrderPaymentRepository;
import com.percy.cursos.repository.TableSessionRepository;

@Service
@Transactional
public class MesaService {

    private final MesaRepository mesaRepository;
    private final PedidoRepository pedidoRepository;
    private final TableSessionRepository tableSessionRepository;
    private final QrOrderPaymentRepository qrOrderPaymentRepository;

    public MesaService(
            MesaRepository mesaRepository,
            PedidoRepository pedidoRepository,
            TableSessionRepository tableSessionRepository,
            QrOrderPaymentRepository qrOrderPaymentRepository) {
        this.mesaRepository = mesaRepository;
        this.pedidoRepository = pedidoRepository;
        this.tableSessionRepository = tableSessionRepository;
        this.qrOrderPaymentRepository = qrOrderPaymentRepository;
    }

    @Transactional(readOnly = true)
    public List<Mesa> listarTodas() {
        return mesaRepository.findAllByOrderByNumeroMesaAsc();
    }

    @Transactional(readOnly = true)
    public List<Mesa> listarPorEstado(String estado) {
        return mesaRepository.findByEstado(estado);
    }

    @Transactional(readOnly = true)
    public Mesa obtenerPorId(Integer id) {
        return mesaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Mesa no encontrada con ID: " + id));
    }

    public Mesa crear(MesaDTO dto) {
        if (mesaRepository.existsByNumeroMesa(dto.getNumeroMesa())) {
            throw new ConflictException("Ya existe una mesa registrada como: " + dto.getNumeroMesa());
        }

        Mesa mesa = new Mesa();
        mesa.setNumeroMesa(dto.getNumeroMesa());
        mesa.setCapacidad(dto.getCapacidad());
        mesa.setEstado("LIBRE");

        return mesaRepository.save(mesa);
    }

    public Mesa actualizar(Integer id, MesaDTO dto) {
        Mesa mesa = obtenerPorId(id);

        if (!mesa.getNumeroMesa().equals(dto.getNumeroMesa()) && mesaRepository.existsByNumeroMesa(dto.getNumeroMesa())) {
            throw new ConflictException("Ya existe una mesa registrada como: " + dto.getNumeroMesa());
        }

        mesa.setNumeroMesa(dto.getNumeroMesa());
        mesa.setCapacidad(dto.getCapacidad());
        if (dto.getEstado() != null) {
            mesa.setEstado(dto.getEstado());
        }

        return mesaRepository.save(mesa);
    }

    public void eliminar(Integer id) {
        Mesa mesa = obtenerPorId(id);
        if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("No se puede eliminar una mesa que está " + mesa.getEstado());
        }
        if (pedidoRepository.findActivoPorMesa(id).isPresent()) {
            throw new ConflictException("No se puede eliminar una mesa con pedidos activos");
        }
        // SQLite no aplica claves foráneas: borrarla dejaría pedidos y ventas históricas apuntando a una mesa inexistente
        if (pedidoRepository.existsByMesaId(id)) {
            throw new ConflictException("No se puede eliminar la " + mesa.getNumeroMesa()
                    + " porque tiene comandas en el historial; puedes renombrarla o dejarla sin uso");
        }
        mesaRepository.delete(mesa);
    }

    public Mesa cambiarEstado(Integer id, String nuevoEstado) {
        Mesa mesa = obtenerPorId(id);
        mesa.setEstado(nuevoEstado);
        return mesaRepository.save(mesa);
    }

    public Mesa abrirMesa(Integer id) {
        Mesa mesa = obtenerPorId(id);
        if (!"LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("La " + mesa.getNumeroMesa() + " ya se encuentra " + mesa.getEstado());
        }
        mesa.setEstado("OCUPADA");
        return mesaRepository.save(mesa);
    }

    public Mesa solicitarCuenta(Integer id) {
        Mesa mesa = obtenerPorId(id);
        if ("LIBRE".equalsIgnoreCase(mesa.getEstado())) {
            throw new ConflictException("La " + mesa.getNumeroMesa() + " está libre, no se puede pedir cuenta");
        }
        mesa.setEstado("PIDIENDO_CUENTA");
        return mesaRepository.save(mesa);
    }

    // Liberación manual: se rechaza si la mesa aún tiene una comanda sin pagar o pagos QR sin liquidar
    public Mesa liberarMesa(Integer id) {
        Mesa mesa = obtenerPorId(id);
        if (pedidoRepository.findActivoPorMesa(id).isPresent()) {
            throw new ConflictException("La " + mesa.getNumeroMesa()
                    + " tiene una comanda sin cobrar. Cóbrala o cancélala antes de liberar la mesa");
        }
        tableSessionRepository.findCurrentByMesaId(id).ifPresent(session -> {
            if (qrOrderPaymentRepository.hasPendingSettlementInSession(session.getId())) {
                throw new ConflictException("La " + mesa.getNumeroMesa()
                        + " tiene órdenes QR pendientes de cobro o verificación");
            }
            session.setStatus(TableSessionStatus.CLOSED);
            session.setClosedAt(LocalDateTime.now());
            tableSessionRepository.save(session);
        });
        mesa.setEstado("LIBRE");
        return mesaRepository.save(mesa);
    }

    // Liberación interna tras el cobro de una comanda POS (mantiene la mesa ocupada si hay pagos QR pendientes)
    public Mesa liberarMesaForzado(Integer id) {
        Mesa mesa = obtenerPorId(id);
        var currentSession = tableSessionRepository.findCurrentByMesaId(id);
        if (currentSession.isPresent()) {
            var session = currentSession.get();
            if (qrOrderPaymentRepository.hasPendingSettlementInSession(session.getId())) {
                mesa.setEstado("OCUPADA");
                return mesaRepository.save(mesa);
            }
            session.setStatus(TableSessionStatus.CLOSED);
            session.setClosedAt(LocalDateTime.now());
            tableSessionRepository.save(session);
        }
        mesa.setEstado("LIBRE");
        return mesaRepository.save(mesa);
    }

    public Mesa toggleQrEnabled(Integer id, boolean enabled) {
        Mesa mesa = obtenerPorId(id);
        mesa.setQrEnabled(enabled);
        return mesaRepository.save(mesa);
    }

    public Mesa regenerateQrToken(Integer id) {
        Mesa mesa = obtenerPorId(id);
        mesa.setQrToken(UUID.randomUUID().toString());
        return mesaRepository.save(mesa);
    }

    public void trasladarMesa(Integer mesaOrigenId, Integer mesaDestinoId) {
        if (mesaOrigenId.equals(mesaDestinoId)) {
            throw new ConflictException("La mesa de origen y destino no pueden ser la misma");
        }

        Mesa mesaOrigen = obtenerPorId(mesaOrigenId);
        Mesa mesaDestino = obtenerPorId(mesaDestinoId);

        if ("LIBRE".equalsIgnoreCase(mesaOrigen.getEstado())) {
            throw new ConflictException("La mesa de origen está libre, no hay comanda para trasladar");
        }
        if (!"LIBRE".equalsIgnoreCase(mesaDestino.getEstado())) {
            throw new ConflictException("La mesa de destino " + mesaDestino.getNumeroMesa() + " no está libre");
        }
        if (tableSessionRepository.findCurrentByMesaId(mesaOrigenId).isPresent()) {
            throw new ConflictException("La " + mesaOrigen.getNumeroMesa() + " tiene una sesión QR activa; ciérrala o liquídala antes de trasladar la mesa");
        }

        Pedido pedidoActivo = pedidoRepository.findActivoPorMesa(mesaOrigenId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la " + mesaOrigen.getNumeroMesa()));

        pedidoActivo.setMesa(mesaDestino);
        pedidoRepository.save(pedidoActivo);

        mesaDestino.setEstado(mesaOrigen.getEstado());
        mesaOrigen.setEstado("LIBRE");

        mesaRepository.save(mesaDestino);
        mesaRepository.save(mesaOrigen);
    }

    public void fusionarMesas(Integer mesaOrigenId, Integer mesaDestinoId) {
        if (mesaOrigenId.equals(mesaDestinoId)) {
            throw new ConflictException("No se puede fusionar una mesa consigo misma");
        }

        Mesa mesaOrigen = obtenerPorId(mesaOrigenId);
        Mesa mesaDestino = obtenerPorId(mesaDestinoId);

        if ("LIBRE".equalsIgnoreCase(mesaOrigen.getEstado())) {
            throw new ConflictException("La mesa de origen " + mesaOrigen.getNumeroMesa() + " está libre, no tiene consumos para fusionar");
        }
        if ("LIBRE".equalsIgnoreCase(mesaDestino.getEstado())) {
            throw new ConflictException("La mesa de destino " + mesaDestino.getNumeroMesa() + " está libre. Use 'trasladar mesa' si desea mover la cuenta");
        }
        if (tableSessionRepository.findCurrentByMesaId(mesaOrigenId).isPresent()) {
            throw new ConflictException("La " + mesaOrigen.getNumeroMesa() + " tiene una sesión QR activa; ciérrala o liquídala antes de fusionar");
        }

        Pedido pedidoOrigen = pedidoRepository.findActivoPorMesa(mesaOrigenId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la mesa " + mesaOrigen.getNumeroMesa()));

        Pedido pedidoDestino = pedidoRepository.findActivoPorMesa(mesaDestinoId)
                .orElseThrow(() -> new ResourceNotFoundException("No hay comanda activa para la mesa " + mesaDestino.getNumeroMesa()));

        // Se clonan los ítems hacia la comanda destino (orphanRemoval elimina los originales del pedido origen)
        List<DetallePedido> detallesOrigen = new ArrayList<>(pedidoOrigen.getDetalles());
        for (DetallePedido dp : detallesOrigen) {
            DetallePedido copia = new DetallePedido(dp.getProducto(), dp.getCantidad(), dp.getPrecioUnitario(), dp.getNotasPreparacion());
            copia.setEstadoPreparacion(dp.getEstadoPreparacion());
            copia.setFechaHoraEnvio(dp.getFechaHoraEnvio());
            pedidoDestino.addDetalle(copia);
        }
        pedidoOrigen.getDetalles().clear();
        pedidoOrigen.recalcularTotal();

        pedidoOrigen.setEstado("ANULADO");
        pedidoRepository.save(pedidoOrigen);
        pedidoRepository.save(pedidoDestino);

        mesaOrigen.setEstado("LIBRE");
        mesaRepository.save(mesaOrigen);
    }
}
