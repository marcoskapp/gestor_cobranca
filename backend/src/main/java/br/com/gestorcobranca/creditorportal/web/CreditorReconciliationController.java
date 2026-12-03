package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.ReconciliationFile;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.InputStreamResource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Arquivo de baixas do portal do credor (layout v1, ADR 0013): movimentos × título disponibilizados no período, para a
 * baixa no sistema de gestão do credor. Só o ator {@code CREDITOR}; a permissão ({@code CREDITOR_RECONCILIATION_EXPORT})
 * e o credor (sempre o do ator) são conferidos no caso de uso. Gerado na hora e não guardado: 5 por minuto por pessoa,
 * uma geração por pessoa e no máximo 2 por instância (429). Anexo {@code conciliacao-<inicio>-a-<fim>.csv}, sem cache,
 * {@code nosniff}, com o SHA-256 em {@code X-Content-SHA256} e a versão em {@code X-Layout-Version} (RS-136, RS-140).
 */
@RestController
@RequestMapping(ApiPaths.CREDITOR + "/reconciliation-file")
@PreAuthorize("hasAuthority('ACTOR_CREDITOR')")
class CreditorReconciliationController {

    private final CreditorStatementUseCases statements;
    private final CreditorReadLimiter limiter;
    private final CreditorExportGate exportGate;

    CreditorReconciliationController(CreditorStatementUseCases statements, CreditorReadLimiter limiter,
                                     CreditorExportGate exportGate) {
        this.statements = statements;
        this.limiter = limiter;
        this.exportGate = exportGate;
    }

    @GetMapping
    ResponseEntity<InputStreamResource> download(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, HttpServletResponse http) {
        limiter.acquire(CreditorExportGate.OPERATION, CreditorReadLimiter.EXPORT_LIMIT_PER_MINUTE, http);
        exportGate.acquire(http);
        try {
            ReconciliationFile file = statements.reconciliationFile(from, to);
            ResponseEntity<InputStreamResource> response = CreditorStatementController.attachment(file.file());
            return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders())
                    .header("X-Layout-Version", String.valueOf(file.layoutVersion())).body(response.getBody());
        } finally {
            exportGate.release();
        }
    }
}
