package br.com.gestorcobranca.companyregistry.web;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations.OperationCommand;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations.Overview;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryOperations.RequestView;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Base do CNPJ na área da plataforma ({@code companyregistry.md} §7, ADR 0019): andamento dos meses e pedidos de
 * liberar, voltar ao anterior ou tentar de novo. O serviço confere de novo o tenant da plataforma e a permissão.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/platform/company-registry")
class CompanyRegistryPlatformController {

    private final CompanyRegistryOperations operations;

    CompanyRegistryPlatformController(CompanyRegistryOperations operations) {
        this.operations = operations;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PLATFORM_COMPANY_REGISTRY_VIEW')")
    Overview overview() {
        return operations.overview();
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PLATFORM_COMPANY_REGISTRY_MANAGE')")
    RequestView request(@Valid @RequestBody OperationRequestBody body) {
        return operations.request(new OperationCommand(body.snapshotId(), body.action(), body.expectedUpdatedAt(),
                body.justification(), body.code()));
    }

    /** O código do autenticador nunca vai para log nem auditoria. */
    record OperationRequestBody(@NotNull UUID snapshotId,
                                @NotNull @Pattern(regexp = "RELEASE|ROLLBACK|RETRY") String action,
                                @NotNull Instant expectedUpdatedAt,
                                @NotBlank @Size(min = CompanyRegistryOperations.JUSTIFICATION_MIN,
                                        max = CompanyRegistryOperations.JUSTIFICATION_MAX) String justification,
                                @NotBlank @Pattern(regexp = "\\d{6}") String code) {

        @Override
        public String toString() {
            return "OperationRequestBody[snapshotId=" + snapshotId + ", action=" + action + "]";
        }
    }
}
