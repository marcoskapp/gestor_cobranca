package br.com.gestorcobranca.companyregistry.domain.service;

import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.LegalNatures;
import br.com.gestorcobranca.companyregistry.domain.model.RegistrationStatus;
import br.com.gestorcobranca.companyregistry.domain.model.RejectionReason;
import br.com.gestorcobranca.companyregistry.domain.model.SpecialStatus;
import br.com.gestorcobranca.shared.domain.Document;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Layout dos Dados Abertos do CNPJ ({@code docs/tecnico/desenho/companyregistry.md} §4): linhas em ISO-8859-1, todos
 * os campos entre aspas duplas, separados por {@code ;}, sem cabeçalho. Só as colunas mínimas saem daqui (decisão
 * 1769); as demais são descartadas na leitura e nunca aparecem em exceção, log ou contagem.
 */
public final class ReceitaLayout {

    /** Colunas do arquivo de Empresas. */
    public static final int COMPANY_COLUMNS = 7;
    /** Colunas do arquivo de Estabelecimentos. */
    public static final int ESTABLISHMENT_COLUMNS = 30;

    private static final String SEPARATOR = "\";\"";
    private static final int MIN_YEAR = 1800;
    private static final int MAX_YEAR = 2100;

    private ReceitaLayout() {
    }

    /** Resultado da leitura de uma linha: o registro ou o motivo da recusa (nunca o conteúdo). */
    public record Parsed<T>(T record, RejectionReason rejection) {

        static <T> Parsed<T> ok(T record) {
            return new Parsed<>(record, null);
        }

        static <T> Parsed<T> rejected(RejectionReason reason) {
            return new Parsed<>(null, reason);
        }

        public boolean accepted() {
            return record != null;
        }
    }

    public static Parsed<CompanyRecord> company(String line) {
        String[] fields = split(line, COMPANY_COLUMNS);
        if (fields == null) {
            return Parsed.rejected(line != null && isQuoted(line) ? RejectionReason.COLUMN_COUNT : RejectionReason.QUOTING);
        }
        String base = fields[0];
        if (!isCnpjPart(base, 8)) {
            return Parsed.rejected(RejectionReason.CNPJ);
        }
        int nature = LegalNatures.fromFileCode(fields[2]);
        if (nature < 0) {
            return Parsed.rejected(RejectionReason.LEGAL_NATURE);
        }
        return Parsed.ok(new CompanyRecord(base, nature));
    }

    public static Parsed<EstablishmentRecord> establishment(String line) {
        String[] fields = split(line, ESTABLISHMENT_COLUMNS);
        if (fields == null) {
            return Parsed.rejected(line != null && isQuoted(line) ? RejectionReason.COLUMN_COUNT : RejectionReason.QUOTING);
        }
        String cnpj = fields[0] + fields[1] + fields[2];
        if (!isCnpjPart(fields[0], 8) || !isCnpjPart(fields[1], 4) || fields[2].length() != 2
                || !Document.isValid(Document.DocumentType.CNPJ, cnpj)) {
            return Parsed.rejected(RejectionReason.CNPJ);
        }
        Optional<RegistrationStatus> status = RegistrationStatus.fromFileCode(fields[5]);
        if (status.isEmpty()) {
            return Parsed.rejected(RejectionReason.STATUS);
        }
        DateField statusDate = date(fields[6]);
        DateField openedOn = date(fields[10]);
        DateField specialDate = date(fields[29]);
        if (statusDate.invalid || openedOn.invalid || specialDate.invalid) {
            return Parsed.rejected(RejectionReason.DATE);
        }
        Integer reason = number(fields[7], 3);
        Integer cnae = number(fields[11], 7);
        if ((reason == null && !fields[7].isEmpty()) || (cnae == null && !fields[11].isEmpty())) {
            return Parsed.rejected(RejectionReason.NUMBER);
        }
        SpecialStatus special = SpecialStatus.classify(fields[28]).orElse(null);
        return Parsed.ok(new EstablishmentRecord(cnpj, status.get(), statusDate.value, reason, openedOn.value, cnae,
                special, special == null ? null : specialDate.value));
    }

    /**
     * Divide a linha em exatamente {@code expected} campos; {@code null} se a linha não estiver entre aspas ou tiver
     * outro número de campos. Aspas soltas dentro de um campo (comuns em nomes) não atrapalham: o separador é a
     * sequência {@code ";"}.
     */
    static String[] split(String line, int expected) {
        if (line == null || !isQuoted(line)) {
            return null;
        }
        String[] fields = new String[expected];
        int start = 1;
        int end = line.length() - 1;
        int index = 0;
        while (true) {
            int next = line.indexOf(SEPARATOR, start);
            if (next < 0 || next >= end) {
                if (index != expected - 1) {
                    return null;
                }
                fields[index] = line.substring(start, end);
                return fields;
            }
            if (index >= expected - 1) {
                return null;
            }
            fields[index++] = line.substring(start, next);
            start = next + SEPARATOR.length();
        }
    }

    private static boolean isQuoted(String line) {
        return line.length() >= 2 && line.charAt(0) == '"' && line.charAt(line.length() - 1) == '"';
    }

    /** Parte do CNPJ em maiúsculas: dígitos e letras A–Z (CNPJ alfanumérico), no tamanho exato. */
    private static boolean isCnpjPart(String value, int length) {
        if (value.length() != length) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z'))) {
                return false;
            }
        }
        return true;
    }

    private record DateField(LocalDate value, boolean invalid) {
    }

    private static final DateField NO_DATE = new DateField(null, false);
    private static final DateField BAD_DATE = new DateField(null, true);

    /** {@code AAAAMMDD}; vazio, {@code 0} e {@code 00000000} valem "sem data". */
    private static DateField date(String raw) {
        if (raw.isEmpty() || raw.equals("0") || raw.equals("00000000")) {
            return NO_DATE;
        }
        if (raw.length() != 8 || !digits(raw)) {
            return BAD_DATE;
        }
        int year = Integer.parseInt(raw, 0, 4, 10);
        if (year < MIN_YEAR || year > MAX_YEAR) {
            return BAD_DATE;
        }
        try {
            return new DateField(LocalDate.of(year, Integer.parseInt(raw, 4, 6, 10), Integer.parseInt(raw, 6, 8, 10)), false);
        } catch (DateTimeException e) {
            return BAD_DATE;
        }
    }

    /** Número sem sinal com até {@code maxDigits} dígitos; vazio ou fora do formato, {@code null}. */
    private static Integer number(String raw, int maxDigits) {
        if (raw.isEmpty() || raw.length() > maxDigits || !digits(raw)) {
            return null;
        }
        return Integer.parseInt(raw);
    }

    private static boolean digits(String raw) {
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) < '0' || raw.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }
}
