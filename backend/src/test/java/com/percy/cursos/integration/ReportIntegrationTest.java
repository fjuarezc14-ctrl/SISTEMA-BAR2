package com.percy.cursos.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.hamcrest.Matchers;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.pdf.PdfReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.percy.cursos.model.CashAuditEvent;
import com.percy.cursos.model.CashRegister;
import com.percy.cursos.model.Pago;
import com.percy.cursos.model.TurnoCaja;
import com.percy.cursos.model.Venta;
import com.percy.cursos.model.Usuario;
import com.percy.cursos.model.WaiterHandover;
import com.percy.cursos.model.WaiterShift;
import com.percy.cursos.repository.CashAuditEventRepository;
import com.percy.cursos.repository.CashRegisterRepository;
import com.percy.cursos.repository.UsuarioRepository;
import com.percy.cursos.repository.TurnoCajaRepository;
import com.percy.cursos.repository.VentaRepository;
import com.percy.cursos.repository.WaiterHandoverRepository;
import com.percy.cursos.repository.WaiterShiftRepository;

@SpringBootTest
@AutoConfigureMockMvc
class ReportIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private CashRegisterRepository registers;
    @Autowired private UsuarioRepository users;
    @Autowired private VentaRepository sales;
    @Autowired private TurnoCajaRepository shifts;
    @Autowired private WaiterShiftRepository waiterShifts;
    @Autowired private WaiterHandoverRepository handovers;
    @Autowired private CashAuditEventRepository audit;
    private final ObjectMapper mapper = new ObjectMapper();
    private final LocalDate reportDay = LocalDate.of(2098, 6, 15);

    @Test
    @Transactional
    void reportEndpointsRespectRoleRegisterAndDate() throws Exception {
        String admin = login("admin", "admin123");
        String cashier = login("cajero1", "caja123");
        var register = registers.findByCode("CAJA-01").orElseThrow();
        var otherRegister = registers.findByCode("CAJA-02").orElseThrow();

        var operator = users.findByUsername("admin").orElseThrow();
        TurnoCaja shift = new TurnoCaja(operator, register, BigDecimal.ZERO);
        shift.setFechaApertura(reportDay.atTime(19, 0));
        shift.setFechaCierre(reportDay.atTime(23, 0));
        shift.setEstado("CERRADO");
        TurnoCaja previous = new TurnoCaja(operator, register, BigDecimal.TEN);
        previous.setConteoEfectivoCiego(BigDecimal.TEN);
        shift.recordOpening(previous, null, null, null);
        shifts.saveAndFlush(shift);

        Venta sale = new Venta();
        sale.setCashRegister(register);
        sale.setUsuario(operator);
        sale.setTurnoCaja(shift);
        sale.setNumeroComprobante("98061501");
        sale.setFechaHoraEmision(reportDay.atTime(21, 0));
        sale.setSubtotal(new BigDecimal("25.00"));
        sale.setTotalVenta(new BigDecimal("25.00"));
        sale.addPago(new Pago(shift, "PLIN", new BigDecimal("25.00"), new BigDecimal("25.00"), BigDecimal.ZERO, null));
        sales.saveAndFlush(sale);

        mvc.perform(report("cash", cashier)).andExpect(status().isForbidden());
        mvc.perform(report("cash", admin).param("cashRegisterId", register.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics[0].value").value(25))
                .andExpect(jsonPath("$.sections[0].rows[0][1]").value(register.getName()))
                .andExpect(jsonPath("$.sections[0].rows[0][2]").value(1))
                .andExpect(jsonPath("$.sections[0].rows[0][3]").value(1))
                .andExpect(jsonPath("$.sections[0].rows[0][6]").value(25))
                .andExpect(jsonPath("$.sections[0].rows[0][9]").value(25))
                .andExpect(jsonPath("$.sections[0].rows[1][0]").value("TOTAL GENERAL"))
                .andExpect(jsonPath("$.sections[0].rows[1][9]").value(25))
                .andExpect(jsonPath("$.sections[2].columns[7].label").value("Total vendido"))
                .andExpect(jsonPath("$.sections[2].rows[0][7]").value(25))
                .andExpect(jsonPath("$.sections[2].columns[9].label").value("Diferencia de apertura"))
                .andExpect(jsonPath("$.sections[2].rows[0][9]").value(-10));
        mvc.perform(report("cash", admin).param("cashRegisterId", otherRegister.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics[0].value").value(0));

        for (String type : new String[] {"sales", "staff", "admissions", "inventory"}) {
            mvc.perform(report(type, admin).param("cashRegisterId", register.getId().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sections").isArray());
        }

        mvc.perform(get("/api/v1/reports/cash").header("Authorization", "Bearer " + admin)
                        .param("from", reportDay.plusDays(1).toString()).param("to", reportDay.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional
    void waiterCashUsesReceivedAmountAndKeepsCustodyOutOfCashierSales() throws Exception {
        String admin = login("admin", "admin123");
        String cashier = login("cajero1", "caja123");
        var waiter = users.save(new Usuario("Mozo de reportes",
                "report-waiter", "unused", null, "ROLE_MESERO"));
        var operator = users.findByUsername("cajero1").orElseThrow();
        var register = registers.save(new CashRegister("CAJA-REPORTE", "Caja del reporte", null, false));
        var otherRegister = registers.findByCode("CAJA-02").orElseThrow();
        TurnoCaja cashierShift = new TurnoCaja(operator, register, BigDecimal.valueOf(60));
        cashierShift.setFechaApertura(LocalDate.now().minusDays(1).atStartOfDay());
        cashierShift.adjustWaiterCash(BigDecimal.valueOf(2));
        shifts.saveAndFlush(cashierShift);

        WaiterShift received = new WaiterShift(waiter, null);
        received.giveFloat(operator, BigDecimal.TEN, null);
        received.recordCollection(BigDecimal.valueOf(30), BigDecimal.valueOf(5));
        received.close(BigDecimal.valueOf(34), null);
        received.receive();
        waiterShifts.saveAndFlush(received);
        handovers.saveAndFlush(new WaiterHandover(received, operator, cashierShift, "Recepción de prueba"));

        WaiterShift pending = new WaiterShift(waiter, null);
        pending.recordCollection(BigDecimal.valueOf(12), BigDecimal.ZERO);
        pending.close(BigDecimal.valueOf(11), null);
        waiterShifts.saveAndFlush(pending);
        audit.saveAndFlush(CashAuditEvent.waiterMovement(CashAuditEvent.Type.WAITER_HANDOVER, operator,
                received, cashierShift, BigDecimal.valueOf(34), "Recepción de prueba"));

        String from = LocalDate.now().minusDays(1).toString();
        String to = LocalDate.now().plusDays(1).toString();
        String reports = "/api/v1/reports/waiter-cash";
        mvc.perform(get(reports).param("from", from).param("to", to).header("Authorization", "Bearer " + cashier))
                .andExpect(status().isForbidden());
        mvc.perform(get(reports).param("from", from).param("to", to)
                        .param("cashRegisterId", register.getId().toString()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics[0].value").value(34))
                .andExpect(jsonPath("$.sections[0].rows[0][1]").value(1))
                .andExpect(jsonPath("$.sections[0].rows[0][2]").value(10))
                .andExpect(jsonPath("$.sections[0].rows[0][3]").value(30))
                .andExpect(jsonPath("$.sections[0].rows[0][4]").value(5))
                .andExpect(jsonPath("$.sections[0].rows[0][6]").value(-1));
        mvc.perform(get(reports).param("from", from).param("to", to)
                        .param("cashRegisterId", otherRegister.getId().toString()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[0].rows").isEmpty());
        mvc.perform(get(reports).param("from", from).param("to", to).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[0].rows[?(@[0] == 'Mozo de reportes')][1]")
                        .value(Matchers.hasItem(2)));

        mvc.perform(get("/api/v1/cash-registers/consolidated-summary").param("from", from).param("to", to)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waiterCashOnHand[?(@.shiftId == %s)].cashOnHand", pending.getId())
                        .value(Matchers.hasItem(11.0)))
                .andExpect(jsonPath("$.waiterCashOnHand[?(@.shiftId == %s)]", received.getId()).isEmpty())
                .andExpect(jsonPath("$.receivedHandovers[?(@.waiterShiftId == %s)].amount", received.getId())
                        .value(Matchers.hasItem(34.0)))
                .andExpect(jsonPath("$.registers[?(@.code == 'CAJA-REPORTE')].shifts[?(@.shiftId == %s)].expectedCash",
                        cashierShift.getId()).value(Matchers.hasItem(62.0)));

        String auditUrl = "/api/v1/cash-audit-events";
        mvc.perform(get(auditUrl).header("Authorization", "Bearer " + cashier)).andExpect(status().isForbidden());
        mvc.perform(get(auditUrl).header("Authorization", "Bearer " + admin)
                        .param("eventType", "WAITER_HANDOVER").param("cashRegisterId", register.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].waiterShiftId").value(received.getId()));
    }

    private MockHttpServletRequestBuilder report(String path, String token) {
        return get("/api/v1/reports/" + path).header("Authorization", "Bearer " + token)
                .param("from", reportDay.toString()).param("to", reportDay.toString());
    }

    @Test
    void adminCanDownloadReportsInBothFormats() throws Exception {
        String admin = login("admin", "admin123");
        String cashier = login("cajero1", "caja123");
        mvc.perform(report("cash.xlsx", cashier)).andExpect(status().isForbidden());
        mvc.perform(report("cash.pdf", cashier)).andExpect(status().isForbidden());

        for (String type : new String[] {"cash", "waiter-cash", "sales", "staff", "admissions", "inventory"}) {
            byte[] excel = mvc.perform(report(type + ".xlsx", admin))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .andExpect(header().exists("Content-Disposition"))
                    .andReturn().getResponse().getContentAsByteArray();
            assertTrue(excel.length > 0);
            try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(excel))) {
                assertNotNull(workbook.getSheet("Resumen"));
                assertTrue(workbook.getNumberOfSheets() > 1);
                assertEquals(CellType.NUMERIC, workbook.getSheet("Resumen").getRow(5).getCell(1).getCellType());
            }

            byte[] pdf = mvc.perform(report(type + ".pdf", admin))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andExpect(header().exists("Content-Disposition"))
                    .andReturn().getResponse().getContentAsByteArray();
            assertTrue(pdf.length > 5);
            assertEquals("%PDF-", new String(pdf, 0, 5, StandardCharsets.US_ASCII));
            PdfReader reader = new PdfReader(pdf);
            try {
                assertTrue(reader.getNumberOfPages() > 0);
            } finally {
                reader.close();
            }
        }
    }

    private String login(String username, String password) throws Exception {
        String result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.createObjectNode().put("username", username).put("password", password).toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(result).get("token").asText();
    }
}
