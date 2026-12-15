package com.percy.cursos.controller;

import com.percy.cursos.security.PinLookup;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.percy.cursos.dto.AuthResponse;
import com.percy.cursos.dto.LoginRequest;
import com.percy.cursos.dto.PinLoginRequest;
import com.percy.cursos.dto.RegisterRequest;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.TooManyAttemptsException;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.security.JwtService;
import com.percy.cursos.security.LoginAttemptService;
import com.percy.cursos.service.HistorialAccesoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * Controlador de autenticación para JaranaBar.
 * Soporta login tradicional y login táctil rápido con PIN de 4 dígitos, protegido con Rate Limiting.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final PinLookup pins;
    private final AuthenticationManager authenticationManager;
    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttempts;
    private final HistorialAccesoService historialAccesoService;

    public AuthController(
            AuthenticationManager authenticationManager,
            UsuarioRepository usuarioRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            LoginAttemptService loginAttempts,
            HistorialAccesoService historialAccesoService, PinLookup pins) {
        this.pins = pins;
        this.authenticationManager = authenticationManager;
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginAttempts = loginAttempts;
        this.historialAccesoService = historialAccesoService;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest req) {
        if (usuarioRepository.existsByUsername(req.getUsername())) {
            throw new ConflictException("El usuario '" + req.getUsername() + "' ya existe");
        }

        Usuario usuario = new Usuario();
        usuario.setNombreCompleto(req.getUsername());
        usuario.setUsername(req.getUsername());
        usuario.setPassword(passwordEncoder.encode(req.getPassword()));
        usuario.setRol("ROLE_MESERO");
        usuario.setActivo(true);

        usuarioRepository.save(usuario);

        UserDetails userDetails = org.springframework.security.core.userdetails.User
                .withUsername(usuario.getUsername())
                .password(usuario.getPassword())
                .authorities(usuario.getRol())
                .build();

        String token = jwtService.generateToken(userDetails, usuario.getRol());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AuthResponse(token, usuario.getUsername(), usuario.getRol()));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest req, HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();

        if (loginAttempts.estaBloqueado(req.getUsername())) {
            throw new TooManyAttemptsException("Demasiados intentos fallidos. Intenta de nuevo más tarde");
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(req.getUsername(), req.getPassword()));
        } catch (AuthenticationException ex) {
            // Incluye DisabledException (empleado inactivo): antes caía en el 500 genérico.
            // Se responde siempre el mismo 401 para no revelar si la cuenta existe o está inactiva.
            loginAttempts.registrarFallo(req.getUsername());
            usuarioRepository.findByUsername(req.getUsername())
                    .ifPresent(u -> historialAccesoService.registrarAcceso(u, "PASSWORD", false, clientIp));
            throw new BadCredentialsException("Usuario o password incorrectos");
        }
        loginAttempts.registrarExito(req.getUsername());

        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        String rol = userDetails.getAuthorities().iterator().next().getAuthority();

        Usuario usuario = usuarioRepository.findByUsername(userDetails.getUsername()).orElse(null);
        if (usuario != null) {
            historialAccesoService.registrarAcceso(usuario, "PASSWORD", true, clientIp);
        }

        String token = jwtService.generateToken(userDetails, rol);

        java.util.List<String> modulos = usuarioRepository.findByUsername(userDetails.getUsername())
                .map(Usuario::getModulosPermitidos)
                .orElse(java.util.List.of());
        return ResponseEntity.ok(new AuthResponse(token, userDetails.getUsername(), rol, modulos));
    }

    @PostMapping("/pin-login")
    public ResponseEntity<AuthResponse> pinLogin(@Valid @RequestBody PinLoginRequest req, HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();
        String pinKey = "pin_ip_" + clientIp;

        // Rate Limiting: Si se falla el PIN 5 veces consecutivas desde esta terminal, se bloquea por seguridad
        if (loginAttempts.estaBloqueado(pinKey)) {
            throw new TooManyAttemptsException("Demasiados intentos fallidos de PIN. Terminal bloqueada temporalmente por seguridad");
        }

        Usuario usuario = usuarioRepository.findByPinDigest(pins.digest(req.getPin()))
                .orElse(null);

        if (usuario == null) {
            loginAttempts.registrarFallo(pinKey);
            throw new BadCredentialsException("PIN no reconocido o inválido");
        }

        if (!Boolean.TRUE.equals(usuario.getActivo())) {
            historialAccesoService.registrarAcceso(usuario, "PIN", false, clientIp);
            throw new BadCredentialsException("El usuario asignado a este PIN está inactivo");
        }

        loginAttempts.registrarExito(pinKey);
        historialAccesoService.registrarAcceso(usuario, "PIN", true, clientIp);

        UserDetails userDetails = org.springframework.security.core.userdetails.User
                .withUsername(usuario.getUsername())
                .password(usuario.getPassword())
                .authorities(usuario.getRol())
                .build();

        String token = jwtService.generateToken(userDetails, usuario.getRol());

        return ResponseEntity.ok(new AuthResponse(token, usuario.getUsername(), usuario.getRol(), usuario.getModulosPermitidos()));
    }
}