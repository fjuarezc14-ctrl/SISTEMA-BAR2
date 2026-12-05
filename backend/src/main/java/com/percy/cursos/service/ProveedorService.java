package com.percy.cursos.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.ProveedorDTO;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Proveedor;
import com.percy.cursos.repository.CompraRepository;
import com.percy.cursos.repository.ProveedorRepository;

@Service
@Transactional
public class ProveedorService {

    private final ProveedorRepository proveedorRepository;
    private final CompraRepository compraRepository;

    public ProveedorService(ProveedorRepository proveedorRepository, CompraRepository compraRepository) {
        this.proveedorRepository = proveedorRepository;
        this.compraRepository = compraRepository;
    }

    @Transactional(readOnly = true)
    public List<Proveedor> listarTodos() {
        return proveedorRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Proveedor obtenerPorId(Integer id) {
        return proveedorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Proveedor no encontrado con ID: " + id));
    }

    @Transactional(readOnly = true)
    public Proveedor obtenerPorRuc(String rucDni) {
        return proveedorRepository.findByRucDni(rucDni)
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró proveedor con RUC/DNI: " + rucDni));
    }

    public Proveedor crear(ProveedorDTO dto) {
        if (proveedorRepository.existsByRucDni(dto.getRucDni())) {
            throw new ConflictException("Ya existe un proveedor registrado con el RUC/DNI: " + dto.getRucDni());
        }

        Proveedor p = new Proveedor();
        p.setRucDni(dto.getRucDni());
        p.setRazonSocial(dto.getRazonSocial());
        p.setTelefono(dto.getTelefono());
        p.setEmail(dto.getEmail());
        p.setDireccion(dto.getDireccion());
        p.setContactoNombre(dto.getContactoNombre());

        return proveedorRepository.save(p);
    }

    public Proveedor actualizar(Integer id, ProveedorDTO dto) {
        Proveedor p = obtenerPorId(id);

        if (!p.getRucDni().equalsIgnoreCase(dto.getRucDni()) && proveedorRepository.existsByRucDni(dto.getRucDni())) {
            throw new ConflictException("Ya existe un proveedor registrado con el RUC/DNI: " + dto.getRucDni());
        }

        p.setRucDni(dto.getRucDni());
        p.setRazonSocial(dto.getRazonSocial());
        p.setTelefono(dto.getTelefono());
        p.setEmail(dto.getEmail());
        p.setDireccion(dto.getDireccion());
        p.setContactoNombre(dto.getContactoNombre());

        return proveedorRepository.save(p);
    }

    public void eliminar(Integer id) {
        Proveedor p = obtenerPorId(id);
        // Conservar el proveedor cuando tiene compras registradas
        if (compraRepository.existsByProveedorId(id)) {
            throw new ConflictException("No se puede eliminar el proveedor porque tiene compras registradas");
        }
        proveedorRepository.delete(p);
    }
}
