package com.percy.cursos.model;

import com.percy.cursos.exception.ConflictException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;

class RecetaTest {
    @Test
    void aperturaMatchesHibernateMapping() {
        var registry = new org.hibernate.boot.registry.StandardServiceRegistryBuilder()
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .build();
        try {
            var metadata = new org.hibernate.boot.MetadataSources(registry)
                    .addAnnotatedClass(Producto.class).addAnnotatedClass(Categoria.class)
                    .buildMetadata();
            try (var factory = metadata.buildSessionFactory()) {
                var table = metadata.getCollectionBinding(Producto.class.getName() + ".receta").getCollectionTable();
                assertEquals("receta_insumos", table.getName());
                assertEquals(java.util.Set.of("producto_id", "insumo_id", "cantidad"),
                        table.getColumns().stream().map(c -> c.getName()).collect(java.util.stream.Collectors.toSet()));
            }
        } finally {
            org.hibernate.boot.registry.StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @Test
    void sharedComponentsLimitPortionsAndReturnOnCancellation() {
        Producto cerveza = new Producto(), hielo = new Producto(), balde = new Producto();
        cerveza.setStockActual(15);
        hielo.setStockActual(3);
        ReflectionTestUtils.setField(hielo, "soloInsumo", true);
        ReflectionTestUtils.setField(balde, "receta", Map.of(cerveza, 6, hielo, 2));
        assertEquals(1, balde.getStockActual());
        assertThrows(ConflictException.class, () -> balde.moverExistencias(-2));
        assertEquals(15, cerveza.getStockActual());
        balde.moverExistencias(-1);
        assertFalse(balde.getDisponible());
        assertEquals(9, cerveza.getStockActual());
        assertEquals(1, hielo.getStockActual());
        balde.moverExistencias(1);
        assertEquals(15, cerveza.getStockActual());
        assertEquals(3, hielo.getStockActual());
        assertTrue(balde.getDisponible());
        assertFalse(hielo.getDisponible());
        cerveza.moverExistencias(-10);
        assertEquals(0, balde.getStockActual());
    }
}
