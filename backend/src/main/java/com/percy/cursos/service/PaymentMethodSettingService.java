package com.percy.cursos.service;

import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.percy.cursos.dto.PaymentMethodSettingRequest;
import com.percy.cursos.dto.PaymentMethodSettingResponse;
import com.percy.cursos.dto.PublicPaymentMethodResponse;
import com.percy.cursos.exception.BadRequestException;
import com.percy.cursos.exception.ConflictException;
import com.percy.cursos.exception.ResourceNotFoundException;
import com.percy.cursos.model.DigitalPaymentChannel;
import com.percy.cursos.model.PaymentMethodSetting;
import com.percy.cursos.repository.PaymentMethodSettingRepository;
import com.percy.cursos.service.storage.FileContent;
import com.percy.cursos.service.storage.FileStorageService;
import com.percy.cursos.service.storage.StorageArea;
import com.percy.cursos.service.storage.StoredFile;
import com.percy.cursos.util.InputSanitizer;

/**
 * Configuración de los QRs oficiales de Yape y Plin del bar.
 * El Administrador edita titular/celular, sube la imagen del QR y habilita el canal;
 * el kiosco público solo ve los canales habilitados y completos.
 */
@Service
@Transactional
public class PaymentMethodSettingService {

    private static final Logger log = LoggerFactory.getLogger(PaymentMethodSettingService.class);

    // Celular peruano: 9 dígitos iniciando en 9
    private static final Pattern PERU_MOBILE = Pattern.compile("^9\\d{8}$");
    // Nombre de titular: letras (con tildes), espacios, punto, apóstrofo y guion
    private static final Pattern HOLDER_NAME = Pattern.compile("^[\\p{L}][\\p{L} .'-]{1,79}$");

    private static final String ADMIN_QR_URL = "/api/v1/payment-method-settings/%s/qr-image?v=%d";
    private static final String PUBLIC_QR_URL = "/api/v1/public/payment-methods/%s/qr-image?v=%d";

    private final PaymentMethodSettingRepository repository;
    private final FileStorageService fileStorageService;

    public PaymentMethodSettingService(PaymentMethodSettingRepository repository, FileStorageService fileStorageService) {
        this.repository = repository;
        this.fileStorageService = fileStorageService;
    }

    @Transactional(readOnly = true)
    public List<PaymentMethodSettingResponse> listAll() {
        return repository.findAllByOrderByChannelAsc().stream().map(this::toAdminResponse).toList();
    }

    public PaymentMethodSettingResponse update(String channelPath, PaymentMethodSettingRequest req) {
        PaymentMethodSetting setting = findByChannelOrThrow(channelPath);

        String holderName = InputSanitizer.cleanText(req.holderName());
        if (holderName != null && !HOLDER_NAME.matcher(holderName).matches()) {
            throw new BadRequestException("El nombre del titular solo admite letras y espacios (2 a 80 caracteres)");
        }
        String phone = InputSanitizer.digitsOnly(req.phoneNumber());
        if (phone != null && !PERU_MOBILE.matcher(phone).matches()) {
            throw new BadRequestException("El celular debe tener 9 dígitos y empezar con 9");
        }

        setting.setHolderName(holderName);
        setting.setPhoneNumber(phone);
        if (Boolean.TRUE.equals(req.enabled()) && !setting.isComplete()) {
            throw new ConflictException("Para habilitar " + setting.getChannel()
                    + " primero registra el titular, el celular y sube la imagen del QR");
        }
        if (req.reservationsEnabled() != null) setting.setReservationsEnabled(req.reservationsEnabled());
        if (setting.getReservationsEnabled() && (holderName == null || phone == null)) {
            throw new ConflictException("Para cobrar reservas indica el titular y el celular.");
        }
        setting.setEnabled(Boolean.TRUE.equals(req.enabled()));

        PaymentMethodSetting saved = repository.save(setting);
        log.info("event=payment_method_updated channel={} enabled={}", saved.getChannel(), saved.isEnabled());
        return toAdminResponse(saved);
    }

    /** Reemplaza la imagen del QR oficial; el archivo anterior se elimina tras guardar el nuevo. */
    public PaymentMethodSettingResponse uploadQrImage(String channelPath, MultipartFile file) {
        PaymentMethodSetting setting = findByChannelOrThrow(channelPath);
        StoredFile stored = fileStorageService.store(file, StorageArea.PAYMENT_QR);

        String previous = setting.getQrImagePath();
        setting.setQrImagePath(stored.fileName());
        PaymentMethodSetting saved;
        try {
            saved = repository.saveAndFlush(setting);
        } catch (RuntimeException ex) {
            // Si la BD falla, el archivo recién escrito quedaría huérfano: se elimina y se propaga el error
            log.error("event=payment_qr_save_failed channel={} file={}", setting.getChannel(), stored.fileName(), ex);
            fileStorageService.deleteQuietly(StorageArea.PAYMENT_QR, stored.fileName());
            throw ex;
        }
        if (previous != null && !previous.equals(stored.fileName())) {
            fileStorageService.deleteQuietly(StorageArea.PAYMENT_QR, previous);
        }
        log.info("event=payment_qr_uploaded channel={} file={}", saved.getChannel(), stored.fileName());
        return toAdminResponse(saved);
    }

    /** Imagen del QR para el Administrador (aunque el canal esté deshabilitado). */
    @Transactional(readOnly = true)
    public FileContent loadQrImageForAdmin(String channelPath) {
        PaymentMethodSetting setting = findByChannelOrThrow(channelPath);
        return loadQr(setting);
    }

    // ---------------------------------------------------------------------------------------------
    // Vista pública (kiosco)
    // ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<PublicPaymentMethodResponse> listPublic() {
        return repository.findAllByOrderByChannelAsc().stream()
                .filter(s -> s.isEnabled() && s.isComplete())
                .map(s -> new PublicPaymentMethodResponse(s.getChannel().name(), s.getHolderName(), s.getPhoneNumber(),
                        String.format(PUBLIC_QR_URL, s.getChannel().name(), version(s))))
                .toList();
    }

    /** Imagen pública del QR: solo si el canal está habilitado (404 en otro caso, sin revelar el motivo). */
    @Transactional(readOnly = true)
    public FileContent loadPublicQrImage(String channelPath) {
        PaymentMethodSetting setting = findByChannelOrThrow(channelPath);
        if (!setting.isEnabled() && !setting.getReservationsEnabled()) {
            throw new ResourceNotFoundException("Imagen no disponible");
        }
        return loadQr(setting);
    }

    public List<PublicPaymentMethodResponse> reservationMethods() {
        return repository.findAllByOrderByChannelAsc().stream()
                .filter(PaymentMethodSetting::getReservationsEnabled)
                .map(s -> new PublicPaymentMethodResponse(s.getChannel().name(), s.getHolderName(), s.getPhoneNumber(),
                        s.getQrImagePath() == null ? null : String.format(PUBLIC_QR_URL, s.getChannel().name(), version(s))))
                .toList();
    }

    private FileContent loadQr(PaymentMethodSetting setting) {
        if (setting.getQrImagePath() == null) {
            throw new ResourceNotFoundException("Imagen no disponible");
        }
        return fileStorageService.load(StorageArea.PAYMENT_QR, setting.getQrImagePath());
    }

    private PaymentMethodSetting findByChannelOrThrow(String channelPath) {
        DigitalPaymentChannel channel = DigitalPaymentChannel.parse(channelPath)
                .orElseThrow(() -> new ResourceNotFoundException("Canal de pago no válido"));
        return repository.findByChannel(channel)
                .orElseThrow(() -> new ResourceNotFoundException("Canal de pago no configurado"));
    }

    private PaymentMethodSettingResponse toAdminResponse(PaymentMethodSetting s) {
        boolean hasQr = s.getQrImagePath() != null;
        return new PaymentMethodSettingResponse(
                s.getChannel().name(), s.getHolderName(), s.getPhoneNumber(), s.isEnabled(), s.getReservationsEnabled(), hasQr,
                hasQr ? String.format(ADMIN_QR_URL, s.getChannel().name(), version(s)) : null,
                s.getUpdatedAt());
    }

    // Versión para invalidar la caché del navegador cuando cambia el QR
    private static long version(PaymentMethodSetting s) {
        return s.getUpdatedAt() == null ? 0 : s.getUpdatedAt().atZone(ZoneId.systemDefault()).toEpochSecond();
    }
}
