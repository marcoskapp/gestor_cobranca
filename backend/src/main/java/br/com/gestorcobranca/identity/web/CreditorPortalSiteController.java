package br.com.gestorcobranca.identity.web;

import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.CreditorPortalSiteView;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.SiteCommand;
import br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.SiteLogo;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;

/**
 * Marca própria do credor no portal do credor, na ficha do credor (assessoria): "Configurações do portal". O credor vem
 * só do caminho; o envio do logotipo passa antes pelo {@link CreditorSiteLogoSizeFilter} (413/411 antes de ler o
 * multipart — RS-154).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/creditors/{creditorId}/portal/site")
@PreAuthorize("hasAuthority('CREDITOR_PORTAL_MANAGE')")
class CreditorPortalSiteController {

    private final CreditorPortalSiteAdministration administration;

    CreditorPortalSiteController(CreditorPortalSiteAdministration administration) {
        this.administration = administration;
    }

    @GetMapping
    CreditorPortalSiteView site(@PathVariable UUID creditorId) {
        return administration.site(creditorId);
    }

    @PutMapping
    CreditorPortalSiteView save(@PathVariable UUID creditorId, @Valid @RequestBody SiteRequest request) {
        return administration.save(creditorId, new SiteCommand(request.slug(), request.primaryColor(),
                request.accentColor()));
    }

    @GetMapping("/logo")
    ResponseEntity<InputStreamResource> logo(@PathVariable UUID creditorId) {
        SiteLogo logo = administration.logo(creditorId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(logo.contentType()))
                .cacheControl(CacheControl.noCache()).header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(logo.content()));
    }

    @PutMapping(path = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    CreditorPortalSiteView uploadLogo(@PathVariable UUID creditorId, @RequestPart("file") MultipartFile file) {
        try {
            return administration.uploadLogo(creditorId, file.getInputStream());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DeleteMapping("/logo")
    CreditorPortalSiteView removeLogo(@PathVariable UUID creditorId) {
        return administration.removeLogo(creditorId);
    }

    @PostMapping("/copy-debtor-brand")
    CreditorPortalSiteView copyDebtorBrand(@PathVariable UUID creditorId) {
        return administration.copyDebtorBrand(creditorId);
    }

    /** Formato e reservados conferidos no serviço (422 de formato, 409 genérico de endereço indisponível). */
    record SiteRequest(@NotBlank @Size(max = 60) String slug, @Size(max = 7) String primaryColor,
                       @Size(max = 7) String accentColor) {
    }
}
