package com.percy.cursos.service;

import com.percy.cursos.security.PinLookup;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.percy.cursos.dto.UsuarioDTO;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.RolRepository;
import com.percy.cursos.repository.UsuarioRepository;

@Service
@Transactional
public class UsuarioService {

    private static final String ROL_ADMIN = "ROLE_ADMIN";
    private static final int PASSWORD_MIN = 6;

    private final PinLookup pins;
    private final UsuarioRepository usuarioRepository;
    private final RolRepository rolRepository;
    private final PasswordEncoder passwordEncoder;

    public UsuarioService(UsuarioRepository usuarioRepository, RolRepository rolRepository, PasswordEncoder passwordEncoder, PinLookup pins) {
        this.pins = pins;
        this.usuarioRepository = usuarioRepository;
        this.rolRepository = rolRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public List<Usuario> listarTodos() {
        return usuarioRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Usuario> listarActivos() {
        return usuarioRepository.findByActivoTrue();
    }

    @Transactional(readOnly = true)
    public Usuario obtenerPorId(Integer id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado con ID: " + id));
    }

    @Transactional(readOnly = true)
    public Usuario obtenerPorPin(String pin) {
        return usuarioRepository.findByPinDigest(pins.digest(pin))
                .orElseThrow(() -> new ResourceNotFoundException("No existe usuario asignado a este PIN"));
    }

    private String limpiarPin(String pin) {
        return (pin != null && !pin.isBlank()) ? pin.trim() : null;
    }

    // El rol debe existir en el catálogo de roles (si no, hasRole(...) nunca coincidiría y el empleado quedaría sin acceso)
    private void validarRol(String rol, String actual) {
        if ("ROLE_CAJERO".equals(rol) && !rol.equals(actual)) {
            throw new BadRequestException("Cajero solo está disponible para cuentas históricas");
        }
        if (rol == null || !rol.startsWith("ROLE_") || !rolRepository.existsByNombre(rol)) {
            throw new BadRequestException("El rol '" + rol + "' no existe en el catálogo de roles");
        }
    }

    private void validarPassword(String password) {
        if (password == null || password.isBlank() || password.length() < PASSWORD_MIN) {
            throw new BadRequestException("La contraseña debe tener al menos " + PASSWORD_MIN + " caracteres");
        }
    }

    // Impide dejar el sistema sin ningún Administrador activo (por cambio de rol o desactivación)
    private void protegerUltimoAdmin(Usuario usuario, String nuevoRol, boolean nuevoActivo) {
        boolean eraAdminActivo = ROL_ADMIN.equals(usuario.getRol()) && Boolean.TRUE.equals(usuario.getActivo());
        boolean seguiraAdminActivo = ROL_ADMIN.equals(nuevoRol) && nuevoActivo;
        if (eraAdminActivo && !seguiraAdminActivo && usuarioRepository.countByRolAndActivoTrue(ROL_ADMIN) <= 1) {
            throw new ConflictException("No se puede quitar el último Administrador activo del sistema");
        }
    }

    public Usuario crear(UsuarioDTO dto) {
        if (usuarioRepository.existsByUsername(dto.getUsername())) {
            throw new ConflictException("El nombre de usuario '" + dto.getUsername() + "' ya está en uso");
        }
        validarRol(dto.getRol(), null);
        // Sin contraseña por defecto: cada empleado debe tener una propia
        validarPassword(dto.getPassword());
        String pinLimpio = limpiarPin(dto.getPin());
        if (pinLimpio != null && usuarioRepository.existsByPinDigest(pins.digest(pinLimpio))) {
            throw new ConflictException("El PIN ya está asignado a otro empleado");
        }

        Usuario usuario = new Usuario();
        usuario.setNombreCompleto(dto.getNombreCompleto());
        usuario.setUsername(dto.getUsername());
        usuario.setPassword(passwordEncoder.encode(dto.getPassword()));
        usuario.setPinDigest(pinLimpio == null ? null : pins.digest(pinLimpio));
        usuario.setRol(dto.getRol());
        usuario.setActivo(dto.getActivo() != null ? dto.getActivo() : true);
        usuario.setModulosPermitidosList(dto.getModulosPermitidos());

        return usuarioRepository.save(usuario);
    }

    public Usuario actualizar(Integer id, UsuarioDTO dto) {
        Usuario usuario = obtenerPorId(id);

        if (!usuario.getUsername().equals(dto.getUsername()) && usuarioRepository.existsByUsername(dto.getUsername())) {
            throw new ConflictException("El nombre de usuario '" + dto.getUsername() + "' ya está en uso");
        }
        validarRol(dto.getRol(), usuario.getRol());
        String pinNuevo = limpiarPin(dto.getPin());
        if (pinNuevo != null && !pins.digest(pinNuevo).equals(usuario.getPinDigest()) && usuarioRepository.existsByPinDigest(pins.digest(pinNuevo))) {
            throw new ConflictException("El PIN ya está asignado a otro empleado");
        }
        boolean nuevoActivo = dto.getActivo() != null ? dto.getActivo() : Boolean.TRUE.equals(usuario.getActivo());
        protegerUltimoAdmin(usuario, dto.getRol(), nuevoActivo);

        usuario.setNombreCompleto(dto.getNombreCompleto());
        usuario.setUsername(dto.getUsername());
        // Password en blanco conserva la actual; si se envía, debe cumplir el mínimo
        if (dto.getPassword() != null && !dto.getPassword().isBlank()) {
            validarPassword(dto.getPassword());
            usuario.setPassword(passwordEncoder.encode(dto.getPassword()));
        }
        // Solo se reemplaza el PIN cuando se envía uno nuevo; en blanco conserva el actual
        if (pinNuevo != null) {
            usuario.setPinDigest(pins.digest(pinNuevo));
        }
        usuario.setRol(dto.getRol());
        usuario.setActivo(nuevoActivo);
        if (dto.getModulosPermitidos() != null) {
            usuario.setModulosPermitidosList(dto.getModulosPermitidos());
        }

        return usuarioRepository.save(usuario);
    }

    public void cambiarEstado(Integer id, boolean activo) {
        Usuario usuario = obtenerPorId(id);
        protegerUltimoAdmin(usuario, usuario.getRol(), activo);
        usuario.setActivo(activo);
        usuarioRepository.save(usuario);
    }
}
