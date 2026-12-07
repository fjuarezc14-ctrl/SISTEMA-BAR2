package com.percy.cursos.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import com.percy.cursos.model.Compra;

@Repository
public interface CompraRepository extends JpaRepository<Compra, Integer> {
    @Query("""
            select count(c) > 0 from Compra c where c.proveedor.id = :supplier
            and upper(trim(c.numeroFactura)) = upper(:number)
            and upper(trim(c.tipoComprobante)) = upper(:type)
            """)
    boolean alreadyRegistered(Integer supplier, String type, String number);

    List<Compra> findByProveedorId(Integer proveedorId);
    boolean existsByProveedorId(Integer proveedorId);
    List<Compra> findByFechaCompraBetweenOrderByFechaCompraDesc(LocalDateTime inicio, LocalDateTime fin);
}
