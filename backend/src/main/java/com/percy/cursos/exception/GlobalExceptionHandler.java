package com.percy.cursos.exception;

import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

// Manejo centralizado de errores de los Controllers
@RestControllerAdvice
public class GlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	// 409: dos operaciones modificaron el mismo registro a la vez (bloqueo optimista con @Version).
	// Ej.: dos cajeros abriendo turno en la misma caja en el mismo instante
	@ExceptionHandler({ OptimisticLockingFailureException.class, OptimisticLockException.class })
	public ResponseEntity<ApiError> handleOptimisticLock(Exception ex, HttpServletRequest request) {
		log.warn("event=optimistic_lock_conflict method={} path={} type={}", request.getMethod(), request.getRequestURI(),
				ex.getClass().getSimpleName());
		ApiError error = new ApiError(HttpStatus.CONFLICT.value(), "Conflict",
				"Otra operación modificó este registro al mismo tiempo. Actualiza la pantalla e inténtalo de nuevo.");
		return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
	}

	// 413: archivo más grande que el límite del servidor (spring.servlet.multipart.max-file-size)
	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ApiError> handleMaxUpload(MaxUploadSizeExceededException ex, HttpServletRequest request) {
		log.warn("event=upload_too_large method={} path={}", request.getMethod(), request.getRequestURI());
		ApiError error = new ApiError(HttpStatus.CONTENT_TOO_LARGE.value(), "Payload Too Large",
				"La imagen supera el tamaño máximo permitido de 3 MB");
		return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(error);
	}

	// 400: petición multipart mal formada
	@ExceptionHandler(MultipartException.class)
	public ResponseEntity<ApiError> handleMultipart(MultipartException ex, HttpServletRequest request) {
		log.warn("event=multipart_invalid method={} path={} reason={}", request.getMethod(), request.getRequestURI(), ex.getMessage());
		ApiError error = new ApiError(HttpStatus.BAD_REQUEST.value(), "Bad Request", "No se pudo procesar el archivo enviado");
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
	}

	// 404: recurso no existe
	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<ApiError> handleNotFound(ResourceNotFoundException ex) {
		ApiError error = new ApiError(HttpStatus.NOT_FOUND.value(), "Not Found", ex.getMessage());
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
	}

	// 400: falla Bean Validation (@Valid)
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
		Map<String, String> fieldErrors = new HashMap<>();
		ex.getBindingResult().getFieldErrors()
				.forEach(fe -> fieldErrors.put(fe.getField(), fe.getDefaultMessage()));

		ApiError error = new ApiError(
				HttpStatus.BAD_REQUEST.value(),
				"Bad Request",
				"Uno o mas campos no son validos",
				fieldErrors);
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
	}

	// 401: credenciales o PIN inválidos en login y autorizaciones táctiles
	@ExceptionHandler(BadCredentialsException.class)
	public ResponseEntity<ApiError> handleBadCredentials(BadCredentialsException ex) {
		String mensaje = (ex.getMessage() != null && !ex.getMessage().isBlank())
				? ex.getMessage()
				: "Usuario o password incorrectos";
		ApiError error = new ApiError(HttpStatus.UNAUTHORIZED.value(), "Unauthorized", mensaje);
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(error);
	}

	// 403: autenticado sin rol suficiente
	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex) {
		ApiError error = new ApiError(HttpStatus.FORBIDDEN.value(), "Forbidden", "No tienes permisos para realizar esta accion");
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
	}

	// 400 por JSON malformado o cuerpo ilegible
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex) {
		ApiError error = new ApiError(HttpStatus.BAD_REQUEST.value(), "Bad Request", "El cuerpo de la peticion no es un JSON valido");
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
	}

	// 400 por parámetro de ruta con tipo incorrecto (ej. /productos/abc)
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
		ApiError error = new ApiError(HttpStatus.BAD_REQUEST.value(), "Bad Request", "El parametro '" + ex.getName() + "' no tiene el formato esperado");
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
	}

	// 429 por bloqueo temporal de login tras intentos fallidos
	@ExceptionHandler(TooManyAttemptsException.class)
	public ResponseEntity<ApiError> handleTooMany(TooManyAttemptsException ex) {
		ApiError error = new ApiError(HttpStatus.TOO_MANY_REQUESTS.value(), "Too Many Requests", ex.getMessage());
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(error);
	}

	// 400 por regla de negocio sobre los datos de entrada (ej. rol inexistente, password corto)
	@ExceptionHandler(BadRequestException.class)
	public ResponseEntity<ApiError> handleBadRequest(BadRequestException ex) {
		ApiError error = new ApiError(HttpStatus.BAD_REQUEST.value(), "Bad Request", ex.getMessage());
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
	}

	// 409 por duplicado detectado en el Service/Controller
    @ExceptionHandler(TableUnavailableException.class)
    public ResponseEntity<ApiError> handleTableUnavailable(TableUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError(409, "TABLE_UNAVAILABLE", ex.getMessage()));
    }

	@ExceptionHandler(ConflictException.class)
	public ResponseEntity<ApiError> handleDuplicate(ConflictException ex) {
		ApiError error = new ApiError(HttpStatus.CONFLICT.value(), ex.getCode(), ex.getMessage());
		return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
	}

	// 409 por violación de unicidad en base de datos (ej. mesa o producto duplicado)
	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<ApiError> handleConflict(DataIntegrityViolationException ex) {
		ApiError error = new ApiError(HttpStatus.CONFLICT.value(), "Conflict", "El recurso ya existe o viola una restriccion de datos");
		return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
	}

	// 404 por ruta inexistente
	@ExceptionHandler(NoResourceFoundException.class)
	public ResponseEntity<ApiError> handleNoResource(NoResourceFoundException ex) {
		ApiError error = new ApiError(HttpStatus.NOT_FOUND.value(), "Not Found", "La ruta solicitada no existe");
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
	}

	// 500 genérico con ApiError estructurado
	@ExceptionHandler(Exception.class)
	public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
		if (ex instanceof ErrorResponse er) {
			HttpStatusCode code = er.getStatusCode();
			HttpStatus http = HttpStatus.resolve(code.value());
			String reason = http != null ? http.getReasonPhrase() : "Error";
			ApiError error = new ApiError(code.value(), reason, "La peticion no puede procesarse: " + reason);
			return ResponseEntity.status(code).body(error);
		}
		// Log estructurado con contexto (método y ruta); al cliente solo se le devuelve un mensaje genérico
		log.error("event=unhandled_exception method={} path={} type={}", request.getMethod(), request.getRequestURI(),
				ex.getClass().getName(), ex);
		ApiError error = new ApiError(HttpStatus.INTERNAL_SERVER_ERROR.value(), "Internal Server Error", "Error interno del servidor");
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
	}

}