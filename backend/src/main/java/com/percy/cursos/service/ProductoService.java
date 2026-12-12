package com.percy.cursos.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ProductoDTO;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Categoria;
import com.percy.cursos.model.Producto;
import com.percy.cursos.repository.CategoriaRepository;
import com.percy.cursos.repository.ProductoRepository;

@Service
@Transactional
public class ProductoService {

    private final ProductoRepository productoRepository;
    private final CategoriaRepository categoriaRepository;

    public ProductoService(ProductoRepository productoRepository, CategoriaRepository categoriaRepository) {
        this.productoRepository = productoRepository;
        this.categoriaRepository = categoriaRepository;
    }

    @Transactional(readOnly = true)
    public List<Producto> listarTodos() {
        return productoRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Producto> listarDisponibles() {
        return productoRepository.findByDisponibleTrue().stream().filter(Producto::getDisponible).toList();
    }

    @Transactional(readOnly = true)
    public List<Producto> listarPorCategoria(Integer categoriaId) {
        return productoRepository.findByCategoriaIdAndDisponibleTrue(categoriaId).stream().filter(Producto::getDisponible).toList();
    }

    @Transactional(readOnly = true)
    public List<Producto> buscarPorNombre(String filtro) {
        return productoRepository.buscarPorNombre(filtro);
    }

    @Transactional(readOnly = true)
    public List<Producto> obtenerProductosConStockBajo() {
        return productoRepository.findAll().stream()
                .filter(p -> p.getStockActual() <= p.getStockMinimo())
                .sorted(java.util.Comparator.comparingInt(Producto::getStockActual)).toList();
    }

    @Transactional(readOnly = true)
    public Producto obtenerPorId(Integer id) {
        return productoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con ID: " + id));
    }

    public Producto crear(ProductoDTO dto) {
        Categoria cat = categoriaRepository.findById(dto.getCategoriaId())
                .orElseThrow(() -> new ResourceNotFoundException("Categoría no encontrada con ID: " + dto.getCategoriaId()));

        Producto p = new Producto();
        p.setCategoria(cat);
        p.setNombre(dto.getNombre());
        p.setDescripcion(dto.getDescripcion());
        p.setImagenUrl(dto.getImagenUrl());
        if (!p.isSoloInsumo() && dto.getPrecioVenta().signum() <= 0) {
            throw new BadRequestException("El precio de venta debe ser mayor a 0");
        }
        p.setPrecioVenta(dto.getPrecioVenta());
        p.setCostoReferencial(dto.getCostoReferencial());
        p.setStockActual(dto.getStockActual() != null ? dto.getStockActual() : 0);
        p.setStockMinimo(dto.getStockMinimo() != null ? dto.getStockMinimo() : 5);
        p.setDisponible(p.getStockActual() > 0 && !Boolean.FALSE.equals(dto.getDisponible()));
        p.setRequiresPreparation(!Boolean.FALSE.equals(dto.getRequiresPreparation()));

        return productoRepository.save(p);
    }

    public Producto actualizar(Integer id, ProductoDTO dto) {
        Producto p = obtenerPorId(id);

        if (dto.getCategoriaId() != null && !dto.getCategoriaId().equals(p.getCategoria().getId())) {
            Categoria cat = categoriaRepository.findById(dto.getCategoriaId())
                    .orElseThrow(() -> new ResourceNotFoundException("Categoría no encontrada con ID: " + dto.getCategoriaId()));
            p.setCategoria(cat);
        }

        p.setNombre(dto.getNombre());
        p.setDescripcion(dto.getDescripcion());
        p.setImagenUrl(dto.getImagenUrl());
        if (!p.isSoloInsumo() && dto.getPrecioVenta().signum() <= 0) {
            throw new BadRequestException("El precio de venta debe ser mayor a 0");
        }
        p.setPrecioVenta(dto.getPrecioVenta());
        p.setCostoReferencial(dto.getCostoReferencial());
        if (!p.isPreparadoPorReceta() && dto.getStockActual() != null) p.setStockActual(dto.getStockActual());
        if (dto.getStockMinimo() != null) p.setStockMinimo(dto.getStockMinimo());
        if (!p.isPreparadoPorReceta() && p.getStockActual() == 0) p.setDisponible(false);
        else if (dto.getDisponible() != null) p.setDisponible(dto.getDisponible());
        if (dto.getRequiresPreparation() != null) p.setRequiresPreparation(dto.getRequiresPreparation());

        return productoRepository.save(p);
    }

    public Producto cambiarDisponibilidad(Integer id, boolean disponible) {
        Producto p = obtenerPorId(id);
        if (disponible && p.getStockActual() == 0) {
            throw new ConflictException("Repón el stock antes de habilitar el producto.");
        }
        p.setDisponible(disponible);
        return productoRepository.save(p);
    }

    public Producto cambiarPreparacion(Integer id, boolean requierePreparacion) {
        Producto p = obtenerPorId(id);
        p.setRequiresPreparation(requierePreparacion);
        return productoRepository.save(p);
    }

    public Producto ajustarStock(Integer id, int delta) {
        Producto p = obtenerPorId(id);
        if (p.isPreparadoPorReceta()) throw new ConflictException("Ajusta las existencias de los insumos de la receta.");
        int stockAnterior = p.getStockActual();
        long nuevoStock = (long) stockAnterior + delta;
        if (nuevoStock > Integer.MAX_VALUE) throw new ConflictException("La cantidad excede el stock máximo.");
        if (nuevoStock < 0) {
            throw new ConflictException("Stock insuficiente para '" + p.getNombre() + "'. Stock actual: " + p.getStockActual());
        }
        p.setStockActual((int) nuevoStock);
        if (nuevoStock == 0) {
            p.setDisponible(false); // Bloqueo automático si llega a 0
        } else if (stockAnterior == 0) {
            p.setDisponible(true); // Reactivación automática al reabastecer
        }
        return productoRepository.save(p);
    }
}
