/**
 * Base aberta do CNPJ ({@code docs/tecnico/desenho/companyregistry.md}, ADR 0014): baixa uma vez por mês os Dados
 * Abertos do CNPJ da Receita Federal, guarda só as colunas mínimas de cada estabelecimento (situação cadastral, motivo,
 * situação especial em lista fechada, natureza jurídica, abertura e CNAE principal; para pessoa natural, só situação,
 * data e natureza — decisões 1769 e 1773) numa tabela global de referência e responde por CNPJ.
 * <p>
 * Não conhece devedor, credor nem assessoria e não guarda quem consultou: as tabelas não têm {@code tenant_id} (exceção
 * explícita à ADR 0002) e só são escritas pelo job, com o papel de banco próprio {@code app_reference_loader}. Só o
 * {@code debt} usa a consulta ({@code application.port.in}). A equipe da plataforma opera os meses pela tela "Base do
 * CNPJ" (ADR 0019): o pedido é gravado em {@code operation_request} e aplicado pelo job; o aviso aos outros
 * administradores sai pelo evento {@code shared.events.companyregistry.CompanyRegistryOperationRequested}.
 */
@ApplicationModule(displayName = "Company registry", allowedDependencies = {"shared"})
package br.com.gestorcobranca.companyregistry;

import org.springframework.modulith.ApplicationModule;
