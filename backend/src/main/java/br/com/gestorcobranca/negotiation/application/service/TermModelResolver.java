package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.domain.model.term.AgreementTermTemplate;
import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementTermTemplateRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** Modelo do termo vigente para um credor numa data: a versão publicada do credor ou o padrão da plataforma. */
@Component
class TermModelResolver {

    /** Versão do texto padrão da plataforma (muda quando as seções fixas ou o padrão mudarem de redação). */
    static final int PLATFORM_VERSION = 1;
    /** Versão do leiaute das seções geradas pela plataforma (1 = antes do modelo por credor). */
    static final int LAYOUT_VERSION = 2;

    private final AgreementTermTemplateRepository templates;

    TermModelResolver(AgreementTermTemplateRepository templates) {
        this.templates = templates;
    }

    /**
     * @param templateId nulo = padrão da plataforma
     * @param model      rótulo gravado na evidência ("PLATFORM:1", "CREDITOR:3")
     * @param label      texto impresso no termo
     */
    record Model(TermTemplateContent content, UUID templateId, String templateSha256, String model, String label) {

        static Model platform() {
            return new Model(TermTemplateContent.platformDefault(), null, null, "PLATFORM:" + PLATFORM_VERSION,
                    "modelo padrão da plataforma, versão " + PLATFORM_VERSION);
        }

        static Model of(AgreementTermTemplate t) {
            return new Model(t.content(), t.getId(), t.getContentSha256(), "CREDITOR:" + t.getTemplateVersion(),
                    "modelo do credor, versão " + t.getTemplateVersion());
        }
    }

    Model effective(UUID creditorId, LocalDate date) {
        return templates.findEffectiveCandidates(creditorId).stream()
                .filter(t -> t.isEffectiveOn(date))
                .findFirst()
                .map(Model::of)
                .orElseGet(Model::platform);
    }
}
