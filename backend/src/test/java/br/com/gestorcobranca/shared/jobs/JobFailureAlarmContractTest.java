package br.com.gestorcobranca.shared.jobs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contrato entre as métricas de falha de agendamento do código e os alarmes de
 * infra/terraform/modules/observability/alarms_jobs.tf (decisões 1926 e 1929).
 *
 * <p>O teste reconhece a métrica pelo <b>nome literal</b> no código: {@code "<modulo>.jobs.failures"} (ou
 * {@code .job.failures}) e {@code "<modulo>.refresh.failures"}, escrito como string no {@code counter(...)} ou no
 * {@code Counter.builder(...)}, com a tag logo em seguida ({@code , "job", job)} ou {@code .tag("job", job).register}).
 * Nome montado por concatenação ou constante não é visto — a métrica de falha de agendamento nova segue o padrão
 * literal dos módulos.
 *
 * <p>Confere que: toda métrica do código tem alarme em {@code job_failure_metrics} (e todo alarme tem métrica), salvo as
 * cobertas por outro arquivo, listadas em {@link #COVERED_ELSEWHERE}; a tag do código é a declarada no Terraform (outra
 * tag tiraria a série do {@code SCHEMA} sem aviso); e todo job da lista {@code frequent} (limiar 3) ainda existe como
 * literal no código do módulo dono da métrica (job renomeado sai da lista em vez de ficar nela à toa).
 *
 * <p>Limitação aceita: o teste não confere a frequência do job. Não é preciso para o caso perigoso — o job que não está
 * em {@code frequent} já cai no alarme de limiar 1, então o job diário novo nunca fica sem alarme; o job frequente novo
 * esquecido na lista só faz barulho (limiar 1) até ser classificado.
 */
class JobFailureAlarmContractTest {

    private static final Path SOURCES = Path.of("src/main/java/br/com/gestorcobranca");
    private static final Path TERRAFORM = Path.of("..", "infra", "terraform", "modules", "observability");
    private static final Pattern METRIC =
            Pattern.compile("\"([a-z_]+\\.(?:jobs?|refresh)\\.failures)\"(.{0,80})");
    private static final Pattern TAG =
            Pattern.compile("^(?:, \"(\\w+)\", \\w+\\)|\\)\\.tag\\(\"(\\w+)\", \\w+\\)\\.register).*");
    private static final Pattern TERRAFORM_ENTRY = Pattern.compile(
            "\"([a-z_.]+)\"\\s*=\\s*\\{\\s*tag\\s*=\\s*\"(\\w+)\",\\s*frequent\\s*=\\s*\\[([^\\]]*)]\\s*}");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");

    /** Métricas de falha com alarme em outro arquivo (nome do arquivo de alarmes do módulo de observabilidade). */
    private static final Map<String, String> COVERED_ELSEWHERE = Map.of(
            "portal.job.failures", "alarms_debtor_portal.tf", // debtor-job-failures (≥ 1 em 15 min)
            "companyregistry.refresh.failures", "alarms_company_registry.tf"); // company-registry-* (step, code)

    @Test
    void todaMetricaDeFalhaDeAgendamentoTemAlarmeComATagCerta() throws IOException {
        Map<String, Set<String>> tagsInCode = new TreeMap<>();
        Map<String, StringBuilder> sourcesByModule = new TreeMap<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String source = Files.readString(file);
                String module = SOURCES.relativize(file).getName(0).toString();
                sourcesByModule.computeIfAbsent(module, k -> new StringBuilder()).append(source).append('\n');
                Matcher m = METRIC.matcher(source);
                while (m.find()) {
                    Matcher tag = TAG.matcher(m.group(2));
                    String found = tag.matches() ? (tag.group(1) != null ? tag.group(1) : tag.group(2))
                            : "?" + file.getFileName();
                    tagsInCode.computeIfAbsent(m.group(1), k -> new TreeSet<>()).add(found);
                }
            }
        }

        String alarms = Files.readString(TERRAFORM.resolve("alarms_jobs.tf"));
        Map<String, String> tagInTerraform = new TreeMap<>();
        Map<String, List<String>> frequent = new TreeMap<>();
        Matcher entry = TERRAFORM_ENTRY.matcher(alarms);
        while (entry.find()) {
            tagInTerraform.put(entry.group(1), entry.group(2));
            List<String> jobs = new ArrayList<>();
            Matcher q = QUOTED.matcher(entry.group(3));
            while (q.find()) {
                jobs.add(q.group(1));
            }
            frequent.put(entry.group(1), jobs);
        }

        assertThat(tagsInCode).as("métricas de falha de agendamento no código").containsKeys("portal.job.failures",
                "collection.jobs.failures", "analytics.refresh.failures", "costing.refresh.failures");
        Set<String> expected = new TreeSet<>(tagsInCode.keySet());
        expected.removeAll(COVERED_ELSEWHERE.keySet());
        assertThat(tagInTerraform.keySet()).as("job_failure_metrics de alarms_jobs.tf × métricas do código")
                .isEqualTo(expected);

        for (Map.Entry<String, String> covered : COVERED_ELSEWHERE.entrySet()) {
            assertThat(Files.readString(TERRAFORM.resolve(covered.getValue())))
                    .as("%s coberta por %s", covered.getKey(), covered.getValue())
                    .contains(covered.getKey() + ".count");
        }

        for (Map.Entry<String, String> metric : tagInTerraform.entrySet()) {
            assertThat(tagsInCode.get(metric.getKey())).as("tag de %s no código (Terraform: %s)", metric.getKey(),
                    metric.getValue()).containsExactly(metric.getValue());
            // o job frequente é procurado só no módulo dono da métrica (prefixo sem "_": creditor_portal → creditorportal):
            // nomes genéricos ("sweep", "resume") aparecem em outros módulos e esconderiam uma renomeação
            String module = metric.getKey().substring(0, metric.getKey().indexOf('.')).replace("_", "");
            assertThat(sourcesByModule).as("módulo %s da métrica %s", module, metric.getKey()).containsKey(module);
            String moduleSources = sourcesByModule.get(module).toString();
            for (String job : frequent.get(metric.getKey())) {
                assertThat(moduleSources).as("job frequente %s de %s existe no módulo %s", job, metric.getKey(), module)
                        .contains("\"" + job + "\"");
            }
        }
    }
}
