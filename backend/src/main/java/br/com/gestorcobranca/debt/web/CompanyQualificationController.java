package br.com.gestorcobranca.debt.web;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.AlertView;
import br.com.gestorcobranca.debt.application.port.in.CompanyRegistryAlertUseCases;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.QualificationView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RecordVerificationCommand;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.RegistryCheckView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.SettingsView;
import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.VerificationView;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Qualificação do devedor PJ (docs/negocio/qualificacao-devedor-pj.md): situação da empresa na ficha do devedor,
 * registro da verificação pública (F1), consulta à base aberta do CNPJ (F2.2) e base legal da finalidade.
 */
@RestController
@RequestMapping(ApiPaths.V1)
class CompanyQualificationController {

    private final CompanyQualificationUseCases qualification;
    private final CompanyRegistryAlertUseCases alertUseCases;

    CompanyQualificationController(CompanyQualificationUseCases qualification,
                                   CompanyRegistryAlertUseCases alertUseCases) {
        this.qualification = qualification;
        this.alertUseCases = alertUseCases;
    }

    @GetMapping("/debtors/{debtorId}/company-qualification")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY_VIEW')")
    QualificationView ofDebtor(@PathVariable UUID debtorId) {
        return qualification.ofDebtor(debtorId);
    }

    @PostMapping("/debtors/{debtorId}/company-qualification/verifications")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY')")
    VerificationView record(@PathVariable UUID debtorId, @Valid @RequestBody RecordRequest request) {
        return qualification.record(new RecordVerificationCommand(debtorId, request.kind(), request.source(),
                request.result(), request.verifiedOn(), request.reputationScore(), request.complaintCount(),
                request.note()));
    }

    /** Consulta a situação cadastral na base aberta do CNPJ (F2.2): o documento é o do devedor, nunca do pedido. */
    @PostMapping("/debtors/{debtorId}/company-qualification/registry-check")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY')")
    RegistryCheckView checkRegistry(@PathVariable UUID debtorId) {
        return qualification.checkRegistry(debtorId);
    }

    /**
     * Alertas da Receita abertos no escopo (pendência prioritária, F2.2b). A lista traz a razão social do devedor:
     * exige também {@code DEBTOR_VIEW}, como a ficha a que cada linha leva.
     */
    @GetMapping("/company-registry-alerts")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY_VIEW') and hasAuthority('DEBTOR_VIEW')")
    PageResponse<AlertView> alerts(@RequestParam(defaultValue = "0") @Min(0) int page,
                     @RequestParam(defaultValue = "20") @Min(1) @jakarta.validation.constraints.Max(100) int size) {
        return alertUseCases.open(page, size);
    }

    @PostMapping("/company-registry-alerts/{alertId}/dismiss")
    @PreAuthorize("hasAuthority('DEBTOR_MANAGE')")
    AlertView dismissAlert(@PathVariable UUID alertId, @Valid @RequestBody DismissRequest request) {
        return alertUseCases.dismiss(alertId, request.note());
    }

    @GetMapping("/company-qualification/settings")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY_MANAGE')")
    SettingsView settings() {
        return qualification.settings();
    }

    @PutMapping("/company-qualification/settings/legal-basis")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY_MANAGE')")
    SettingsView registerLegalBasis(@Valid @RequestBody LegalBasisRequest request) {
        return qualification.registerLegalBasis(request.legalBasis(), request.reference());
    }

    @DeleteMapping("/company-qualification/settings/legal-basis")
    @PreAuthorize("hasAuthority('DEBTOR_QUALIFY_MANAGE')")
    SettingsView clearLegalBasis() {
        return qualification.clearLegalBasis();
    }

    record RecordRequest(@NotBlank @Size(max = 30) String kind, @NotBlank @Size(max = 30) String source,
                         @NotBlank @Size(max = 30) String result, @NotNull LocalDate verifiedOn,
                         @DecimalMin("0") @DecimalMax("10") BigDecimal reputationScore,
                         @Min(0) Integer complaintCount, @Size(max = 280) String note) {
    }

    record DismissRequest(@NotBlank @Size(max = 280) String note) {
    }

    record LegalBasisRequest(@NotBlank @Size(max = 30) String legalBasis, @Size(max = 500) String reference) {
    }
}
