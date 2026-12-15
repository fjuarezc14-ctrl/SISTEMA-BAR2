package com.percy.cursos.dto;

// Respuesta del login; el cliente envía el token en Authorization: Bearer <token>
public class AuthResponse {

	private String token;
	private final String tokenType = "Bearer";
	private String username;
	private String rol;
	private java.util.List<String> modulosPermitidos;

	public AuthResponse(String token, String username, String rol) {
		this(token, username, rol, java.util.List.of());
	}

	public AuthResponse(String token, String username, String rol, java.util.List<String> modulosPermitidos) {
		this.token = token;
		this.username = username;
		this.rol = rol;
		this.modulosPermitidos = modulosPermitidos != null ? modulosPermitidos : java.util.List.of();
	}

	public String getToken() {
		return token;
	}

	public String getTokenType() {
		return tokenType;
	}

	public String getUsername() {
		return username;
	}

	public String getRol() {
		return rol;
	}

	public java.util.List<String> getModulosPermitidos() {
		return modulosPermitidos;
	}

}
