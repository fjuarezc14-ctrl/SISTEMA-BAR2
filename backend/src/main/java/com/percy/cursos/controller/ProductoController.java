package com.percy.cursos.controller;

import java.math.BigDecimal;
import java.util.List;
import java.security.Principal;
import com.percy.cursos.model.Categoria;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.ProductoDTO;
import com.percy.cursos.model.Producto;
import com.percy.cursos.service.ProductoService;
import jakarta.validation.Valid;

/**
 * Controlador REST para el catálogo de bebidas, cócteles, piqueos e inventario de JaranaBar.
 * Base URL: /api/v1/productos
 * Nota: Las lecturas GET son públicas para la carta digital interactiva (SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/productos")
public class ProductoController {

    private final ProductoService productoService;

    public ProductoController(ProductoService productoService) {
        this.productoService = productoService;
    }

    // 1. Listar todos los productos (para inventario y administración)
    @GetMapping
    public ResponseEntity<?> listarTodos(Principal principal) {
        return ResponseEntity.ok(catalogo(productoService.listarTodos(), principal));
    }

    // 2. Listar productos disponibles (para comanderas y carta digital)
    @GetMapping("/disponibles")
    public ResponseEntity<?> listarDisponibles(Principal principal) {
        return ResponseEntity.ok(catalogo(productoService.listarDisponibles(), principal));
    }

    // 3. Listar productos disponibles filtrados por categoría
    @GetMapping("/categoria/{categoriaId}")
    public ResponseEntity<?> listarPorCategoria(@PathVariable Integer categoriaId, Principal principal) {
        return ResponseEntity.ok(catalogo(productoService.listarPorCategoria(categoriaId), principal));
    }

    // 4. Búsqueda rápida por nombre (autocompletado en comandas)
    @GetMapping("/buscar")
    public ResponseEntity<?> buscarPorNombre(@RequestParam String filtro, Principal principal) {
        return ResponseEntity.ok(catalogo(productoService.buscarPorNombre(filtro), principal));
    }

    // 5. Alerta dinámica de stock bajo (stockActual <= stockMinimo configurado)
    @GetMapping("/stock-bajo")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Producto>> obtenerProductosConStockBajo() {
        return ResponseEntity.ok(productoService.obtenerProductosConStockBajo());
    }

    // 6. Obtener producto puntual por ID
    @GetMapping("/{id}")
    public ResponseEntity<?> obtenerPorId(@PathVariable Integer id, Principal principal) {
        return ResponseEntity.ok(catalogo(productoService.obtenerPorId(id), principal));
    }

    private Object catalogo(List<Producto> productos, Principal principal) {
        return principal != null ? productos : productos.stream().filter(p -> !p.isSoloInsumo()).map(p -> catalogo(p, null)).toList();
    }

    private Object catalogo(Producto p, Principal principal) {
        return principal != null ? p : new ProductoCarta(p.getId(), p.getNombre(), p.getDescripcion(), p.getCategoria(),
                p.getPrecioVenta(), p.getImagenUrl(), p.getDisponible(), p.getStockActual(), p.getRequiresPreparation());
    }

    private record ProductoCarta(Integer id, String nombre, String descripcion, Categoria categoria,
            BigDecimal precioVenta, String imagenUrl, Boolean disponible, Integer stockActual, boolean requiresPreparation) {}

    // 7. Crear nuevo producto en la carta (solo Administrador)
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Producto> crear(@Valid @RequestBody ProductoDTO dto) {
        Producto nuevo = productoService.crear(dto);
        return ResponseEntity.status(HttpStatus.CREATED).body(nuevo);
    }

    // 8. Actualizar precios, umbral de alerta o datos del producto (solo Administrador)
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Producto> actualizar(@PathVariable Integer id, @Valid @RequestBody ProductoDTO dto) {
        return ResponseEntity.ok(productoService.actualizar(id, dto));
    }

    // 9. Bloqueo o activación rápida de disponibilidad ("Agotado en barra", Admin o Bartender)
    @PatchMapping("/{id}/disponibilidad")
    @PreAuthorize("hasAnyRole('ADMIN', 'BARTENDER')")
    public ResponseEntity<Producto> cambiarDisponibilidad(
            @PathVariable Integer id,
            @RequestParam boolean disponible) {
        return ResponseEntity.ok(productoService.cambiarDisponibilidad(id, disponible));
    }

    @PatchMapping("/{id}/preparacion")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Producto> cambiarPreparacion(
            @PathVariable Integer id,
            @RequestParam boolean requierePreparacion) {
        return ResponseEntity.ok(productoService.cambiarPreparacion(id, requierePreparacion));
    }

    // 10. Ajuste manual de stock por diferencia de inventario (+N o -N, solo Administrador)
    @PatchMapping("/{id}/ajustar-stock")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Producto> ajustarStock(
            @PathVariable Integer id,
            @RequestParam int delta) {
        return ResponseEntity.ok(productoService.ajustarStock(id, delta));
    }
}
