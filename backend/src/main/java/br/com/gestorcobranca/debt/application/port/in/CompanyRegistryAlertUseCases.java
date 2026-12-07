package br.com.gestorcobranca.debt.application.port.in;

import br.com.gestorcobranca.debt.application.port.in.CompanyQualificationUseCases.AlertView;
import br.com.gestorcobranca.shared.paging.PageResponse;

import java.util.UUID;

/**
 * Alertas da Receita como pendência prioritária (qualificação do devedor PJ, F2.2b; decisões 1772, 1837, 1838 e 1840):
 * situação baixada, inapta, suspensa ou nula, ou recuperação judicial ou falência vinda da base aberta do CNPJ, para
 * revisão humana. Nada é suspenso automaticamente (decisão 1761).
 */
public interface CompanyRegistryAlertUseCases {

    /**
     * Abertos no escopo do ator (exige {@code DEBTOR_QUALIFY_VIEW} e {@code DEBTOR_VIEW}: a lista traz a razão social;
     * acesso registrado), a conferência de filial por
     * último e o mais antigo primeiro. Ficam de fora os de devedor sem título em cobrança e os de insolvência já no
     * marcador.
     */
    PageResponse<AlertView> open(int page, int size);

    /**
     * Dispensa com motivo (exige {@code DEBTOR_MANAGE} e escopo sobre todos os credores do devedor; SEG-20261204-52). O
     * mesmo fato da Receita não reabre o alerta. Erros: 404 fora do escopo; {@code company_registry_alert.note_required}
     * e {@code .note_too_long} (422); {@code .closed} e {@code company_qualification.debtor_anonymized} (409).
     */
    AlertView dismiss(UUID alertId, String note);
}
