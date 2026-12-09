package br.com.gestorcobranca.negotiation.web;

import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.ContentInput;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.CreditorTemplateSummary;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.PublishCommand;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.TemplateView;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.VariableView;
import br.com.gestorcobranca.shared.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Modelo do termo de acordo por credor ({@code DRAFT → PUBLISHED → RETIRED}). Texto validado no domínio (422 com
 * código {@code term_template.*}); publicação com quatro olhos e revisão jurídica.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/negotiation/term-templates")
@Tag(name = "Negotiation — modelo do termo", description = "Modelo do termo de acordo por credor")
class AgreementTermTemplateController {

    private static final String READ = "hasAuthority('AGREEMENT_TERM_TEMPLATE_MANAGE') "
            + "or hasAuthority('AGREEMENT_TERM_TEMPLATE_PUBLISH')";

    private final AgreementTermTemplateUseCases templates;

    AgreementTermTemplateController(AgreementTermTemplateUseCases templates) {
        this.templates = templates;
    }

    @GetMapping("/summary")
    @PreAuthorize(READ)
    @Operation(summary = "Situação do modelo por credor (os credores fora da lista usam o modelo padrão)")
    List<CreditorTemplateSummary> summary() {
        return templates.summary();
    }

    @GetMapping("/variables")
    @PreAuthorize(READ)
    @Operation(summary = "Campos que o texto do modelo pode usar")
    List<VariableView> variables() {
        return templates.variables();
    }

    @GetMapping
    @PreAuthorize(READ)
    @Operation(summary = "Versões do modelo do credor, da mais recente para a mais antiga")
    List<TemplateView> versions(@RequestParam UUID creditorId) {
        return templates.versions(creditorId);
    }

    @GetMapping("/platform-default/preview")
    @PreAuthorize(READ)
    @Operation(summary = "Prévia do modelo padrão da plataforma com dados fictícios")
    ResponseEntity<byte[]> previewPlatformDefault(@RequestParam UUID creditorId) {
        return TermResponses.file(templates.previewPlatformDefault(creditorId));
    }

    @GetMapping("/{id}")
    @PreAuthorize(READ)
    TemplateView get(@PathVariable UUID id) {
        return templates.get(id);
    }

    @GetMapping("/{id}/preview")
    @PreAuthorize(READ)
    @Operation(summary = "Prévia da versão com dados fictícios")
    ResponseEntity<byte[]> preview(@PathVariable UUID id) {
        return TermResponses.file(templates.preview(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_MANAGE')")
    @Operation(summary = "Cria o rascunho do modelo do credor")
    TemplateView create(@Valid @RequestBody CreateRequest r) {
        return templates.createDraft(r.creditorId(), r.content().toInput());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_MANAGE')")
    @Operation(summary = "Altera o rascunho (versões publicadas não mudam)")
    TemplateView update(@PathVariable UUID id, @Valid @RequestBody ContentRequest r) {
        return templates.updateDraft(id, r.toInput());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_MANAGE')")
    @Operation(summary = "Descarta o rascunho")
    void discard(@PathVariable UUID id) {
        templates.discardDraft(id);
    }

    @PostMapping("/{id}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_MANAGE')")
    @Operation(summary = "Nova versão em rascunho a partir desta")
    TemplateView newVersion(@PathVariable UUID id) {
        return templates.newVersion(id);
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_PUBLISH')")
    @Operation(summary = "Publica a versão (quem redigiu não publica; 409 se o texto mudou desde a revisão)")
    TemplateView publish(@PathVariable UUID id, @Valid @RequestBody PublishRequest r) {
        return templates.publish(id, new PublishCommand(r.effectiveFrom(), r.reviewedSha256(), r.reviewNote()));
    }

    @PostMapping("/{id}/retire")
    @PreAuthorize("hasAuthority('AGREEMENT_TERM_TEMPLATE_PUBLISH')")
    @Operation(summary = "Aposenta a versão (sem outra vigente, o credor volta ao modelo padrão)")
    TemplateView retire(@PathVariable UUID id, @Valid @RequestBody RetireRequest r) {
        return templates.retire(id, r.effectiveTo());
    }

    /** Limites de tamanho também no domínio, com mensagem por campo. */
    record ContentRequest(@Size(max = 200) String title, @Size(max = 6000) String preamble,
                          @Size(max = 14000) String clauses, @Size(max = 1000) String forum,
                          @Size(max = 120) String signingCity, @Size(max = 10) String debtorDocument) {

        ContentInput toInput() {
            return new ContentInput(title, preamble, clauses, forum, signingCity, debtorDocument);
        }
    }

    record CreateRequest(@NotNull UUID creditorId, @NotNull @Valid ContentRequest content) {
    }

    record PublishRequest(@NotNull LocalDate effectiveFrom, @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String reviewedSha256,
                          @NotBlank @Size(max = 500) String reviewNote) {
    }

    record RetireRequest(@NotNull LocalDate effectiveTo) {
    }
}
