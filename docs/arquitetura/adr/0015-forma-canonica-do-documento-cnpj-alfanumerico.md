# ADR-0015 — Forma canônica do documento (CPF e CNPJ alfanumérico) e detector único

**Situação.** Aceita (04/12/2026). Issue #41; decisões do responsável 1771 e 1774; decisões 1775–1778; levantamento
do `arquiteto`, avaliação preventiva e validações do `engenheiro-seguranca`.

**Contexto.** A Receita emite CNPJ alfanumérico desde 31/07/2026 para inscrições novas (IN RFB 2.229/2024): 14
caracteres, os 12 primeiros `[0-9A-Z]`, os 2 últimos dígitos verificadores calculados pelo módulo 11 sobre o código
ASCII − 48. O `shared.domain.Document` descartava tudo o que não era dígito e a carga completava com zeros à esquerda:
cerca de 0,46% dos CNPJs alfanuméricos viravam o CPF válido de outra pessoa (RB01; SEG-20261204-10). Pelo menos oito
lugares reconheciam CPF/CNPJ em texto por regex própria só numérica (logs, texto enviado à IA, templates, PDF,
buscas), deixando o formato novo em claro (SEG-20261204-12). O blind index (`document_hash`, `document_root_hash`,
portal, titulares) depende da forma canônica e é difícil de reverter.

**Decisão.**

1. **Forma canônica** (a gravada e a indexada): CPF = 11 dígitos; CNPJ = 14 caracteres, `[0-9A-Z]{12}[0-9]{2}`. Na
   entrada: largura total vira ASCII (NFKC), saem só os separadores da máscara (`. - /` e espaços), as letras vão para
   maiúsculas com `Locale.ROOT` **antes** de conferir o dígito verificador e de calcular qualquer HMAC — "ab…" e "AB…"
   são o mesmo CNPJ. Qualquer outro caractere (rótulo, letra de outro alfabeto, letra no dígito verificador) é
   recusado (`document.invalid`), nunca descartado. CPF nunca aceita letra. CNPJ alfanumérico nunca é completado com
   zeros.
2. **Detector único** de documento em texto livre em `shared.domain.DocumentPatterns` (e o mesmo critério no frontend,
   `looksLikeAlphanumericCnpj`): forma com a barra da máscara sempre; sem ela, só com o dígito verificador conferido;
   sem CNPJ reconhecido, o texto volta intacto. Logs, texto enviado à IA, templates, PDF e mascaramento para exibição o
   usam.
3. **Chave de comparação** (`Document.canonicalKey`): dígitos ASCII e letras em maiúsculas, para agrupar, comparar e
   filtrar sem validar; texto sem dígito não identifica documento. Não é a forma gravada.
4. Busca por documento só por POST (nunca na URL), inclusive para CNPJ alfanumérico incompleto ou inválido.

**Alternativas.** Guardar uma forma separada para o alfanumérico (duplica índices); aceitar minúsculas sem normalizar
(dois hashes para o mesmo CNPJ); manter só numérico (descartada pela decisão 1771); mascarar toda sequência
alfanumérica de 14 caracteres sem conferir o dígito verificador (mascararia códigos e identificadores por coincidência).

**Consequências.**

- Valores já gravados não mudam: CPF e CNPJ numéricos mantêm a mesma forma e todos os HMAC continuam iguais; não há
  migração de dados. Única migration: o `check` só numérico de `legal.law_firm.cnpj` (V1704).
- Raiz (8 primeiros caracteres) e estabelecimento (4 seguintes) valem por posição também no formato novo.
- API pública continua na versão 1.0 (mudança aditiva, com changelog): o documento mascarado pode conter letras.
- Pix: o PSP recebe `devedor.cnpj` com letras; se recusar, a instrução vai para falha pelo fluxo atual — conferir na
  homologação de cada PSP (issue #29).
- Um CPF válido com o rótulo "CPF" colado tem a forma de CNPJ alfanumérico (cerca de 0,26% passaria no dígito
  verificador): é recusado como rótulo, nunca lido como CNPJ.
- Identificadores de titulares anonimizados antes do detector único: nova passada do job de troca (V0320,
  idempotente).
- Resíduos aceitos: CNPJ sem a barra e com dígito verificador errado, ou colado a letra, não é reconhecido nos logs;
  planilha que converte em número um CNPJ com uma única letra "E" (notação científica) — a orientação é formatar a
  coluna como texto, e na maior parte dos casos a linha dá erro.
