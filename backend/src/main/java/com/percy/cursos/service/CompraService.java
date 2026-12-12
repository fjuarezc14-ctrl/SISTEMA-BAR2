package com.percy.cursos.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ItemCompraRequest;
import com.percy.cursos.dto.RegistrarCompraRequest;
import com.percy.cursos.dto.RegistrarMermaRequest;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Compra;
import com.percy.cursos.model.DetalleCompra;
import com.percy.cursos.model.Merma;
import com.percy.cursos.model.Producto;
import com.percy.cursos.model.Proveedor;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.CompraRepository;
import com.percy.cursos.repository.MermaRepository;
import com.percy.cursos.repository.ProductoRepository;
import com.percy.cursos.repository.ProveedorRepository;

@Service
@Transactional
public class CompraService {

    private final CompraRepository compraRepository;
    private final ProveedorRepository proveedorRepository;
    private final ProductoRepository productoRepository;
    private final MermaRepository mermaRepository;

    public CompraService(
            CompraRepository compraRepository,
            ProveedorRepository proveedorRepository,
            ProductoRepository productoRepository,
            MermaRepository mermaRepository) {
        this.compraRepository = compraRepository;
        this.proveedorRepository = proveedorRepository;
        this.productoRepository = productoRepository;
        this.mermaRepository = mermaRepository;
    }

    @Transactional(readOnly = true)
    public List<Compra> listarCompras() {
        return compraRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Compra obtenerCompraPorId(Integer id) {
        return compraRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Factura de compra no encontrada con ID: " + id));
    }

    public Compra registrarCompra(RegistrarCompraRequest req, Usuario admin) {
        Proveedor proveedor = proveedorRepository.findForPurchase(req.getProveedorId())
                .orElseThrow(() -> new ResourceNotFoundException("Proveedor no encontrado con ID: " + req.getProveedorId()));

        String number = req.getNumeroFactura().strip();
        String type = req.getTipoComprobante() == null ? "FACTURA" : req.getTipoComprobante().strip();
        if (type.isBlank()) throw new ConflictException("Indica el tipo de comprobante.");
        if (compraRepository.alreadyRegistered(proveedor.getId(), type, number)) {
            throw new ConflictException("Este comprobante ya fue registrado para el proveedor.");
        }
        Compra compra = new Compra();
        compra.setProveedor(proveedor);
        compra.setUsuario(admin);
        compra.setTipoComprobante(type);
        compra.setNumeroFactura(number);
        compra.setFechaCompra(LocalDateTime.now());

        BigDecimal totalAcumulado = BigDecimal.ZERO;

        // Procesar cada ítem recibido e incrementar stock
        for (ItemCompraRequest itemReq : req.getItems()) {
            Producto producto = productoRepository.findById(itemReq.getProductoId())
                    .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con ID: " + itemReq.getProductoId()));

            if (producto.isPreparadoPorReceta()) throw new ConflictException("Registra la compra de los insumos de la receta.");
            DetalleCompra detalle = new DetalleCompra(producto, itemReq.getCantidad(), itemReq.getCostoUnitario());
            compra.addDetalle(detalle);

            totalAcumulado = totalAcumulado.add(detalle.getSubtotal());

            // Incrementar stock físico de mercadería
            int previousStock = producto.getStockActual();
            long newStock = (long) previousStock + itemReq.getCantidad();
            if (newStock > Integer.MAX_VALUE) throw new ConflictException("La cantidad excede el stock máximo.");
            producto.setStockActual((int) newStock);
            producto.setCostoReferencial(itemReq.getCostoUnitario());
            if (previousStock == 0) {
                producto.setDisponible(true);
            }
            productoRepository.save(producto);
        }

        compra.setTotalCompra(totalAcumulado);
        BigDecimal subtotal = totalAcumulado.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP);
        BigDecimal igv = totalAcumulado.subtract(subtotal);
        compra.setSubtotal(subtotal);
        compra.setIgv(igv);

        return compraRepository.save(compra);
    }

    @Transactional(readOnly = true)
    public List<Merma> listarMermas() {
        return mermaRepository.findAll();
    }

    public Merma registrarMerma(RegistrarMermaRequest req, Usuario supervisor) {
        Producto producto = productoRepository.findById(req.getProductoId())
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con ID: " + req.getProductoId()));

        if (producto.getStockActual() < req.getCantidad()) {
            throw new ConflictException("No se puede registrar merma mayor al stock actual (" + producto.getStockActual() + " unidades)");
        }

        // Descontar la merma del inventario
        producto.moverExistencias(-req.getCantidad());
        productoRepository.save(producto);

        Merma merma = new Merma(producto, supervisor, req.getCantidad(), req.getMotivo(), req.getObservacion());
        return mermaRepository.save(merma);
    }
}
