package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries;
import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries.AnonymizedKey;
import br.com.gestorcobranca.ingestion.application.IngestionProperties;
import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.model.ImportBatchRow;
import br.com.gestorcobranca.ingestion.domain.model.SubjectBlock;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRowRepository;
import br.com.gestorcobranca.ingestion.domain.repository.SubjectBlockRepository;
import br.com.gestorcobranca.shared.crypto.ExternalIdDigest.Kind;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Reconferência do titular anonimizado no encerramento do lote (SEG-20261130-05, decisão 1625). */
class SubjectRecheckTest {

    private static final Instant STARTED = Instant.parse("2026-12-01T12:00:00Z");

    private final AnonymizedSubjectQueries anonymized = mock(AnonymizedSubjectQueries.class);
    private final ImportBatchRowRepository rows = mock(ImportBatchRowRepository.class);
    private final SubjectBlockRepository blocks = mock(SubjectBlockRepository.class);
    private final SubjectRecheck recheck = new SubjectRecheck(anonymized, rows, blocks, new IngestionProperties(null, 0,
            0, 0, null, 0, null, null, 0, 0, Duration.ofMinutes(30), null));
    private final UUID batchId = UUID.randomUUID();
    private final UUID creditorId = UUID.randomUUID();

    @Test
    void batchNotStartedHasNoRegisteredRowsAndNothingIsQueried() {
        SubjectRecheck.Found found = recheck.recheck(batch(null));

        assertThat(found.ran()).isFalse();
        assertThat(found.any()).isFalse();
        verifyNoInteractions(anonymized, rows, blocks);
    }

    @Test
    void looksBackFromTheBatchStartWithTheSlackAndReturnsOnlyRowsOutsideTheBlockRecord() {
        UUID found = UUID.randomUUID();
        UUID alreadyBlocked = UUID.randomUUID();
        when(anonymized.anonymizedKeysSince(eq(creditorId), any())).thenReturn(List.of(
                new AnonymizedKey(found, Kind.TITLE, key(1)),
                new AnonymizedKey(alreadyBlocked, Kind.TITLE, key(2)),
                new AnonymizedKey(UUID.randomUUID(), Kind.CONTRACT, key(3))));
        when(blocks.findByBatchIdOrderByCreatedAtAsc(batchId)).thenReturn(List.of(SubjectBlock.foundInLoad(batchId,
                creditorId, null, List.of(new SubjectBlock.Line(5, "R-5", SubjectBlock.MatchedBy.TITLE_REFERENCE)))));
        when(rows.findByBatchIdAndTitleKeyIn(eq(batchId), anyCollection()))
                .thenReturn(List.of(row("52998224725-001", 2, key(1)), row("R-5", 5, key(2))));

        SubjectRecheck.Found result = recheck.recheck(batch(STARTED));

        ArgumentCaptor<Instant> since = ArgumentCaptor.forClass(Instant.class);
        verify(anonymized).anonymizedKeysSince(eq(creditorId), since.capture());
        assertThat(since.getValue()).isEqualTo(STARTED.minus(Duration.ofMinutes(30)));
        // a chave de contrato ainda não tem coluna na linha (SEG-20261130-06): fica fora da busca
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> keys = ArgumentCaptor.forClass(Collection.class);
        verify(rows).findByBatchIdAndTitleKeyIn(eq(batchId), keys.capture());
        assertThat(keys.getValue()).containsExactly(key(1), key(2));
        assertThat(result.ran()).isTrue();
        assertThat(result.lines()).singleElement().satisfies(l -> {
            assertThat(l.getRowNumber()).isEqualTo(2);
            // referência mascarada como no registro do consumidor, nunca o identificador cru
            assertThat(l.getReference()).isEqualTo(SubjectBlock.displayReference("52998224725-001"));
            assertThat(l.getMatchedBy()).isEqualTo(SubjectBlock.MatchedBy.TITLE_REFERENCE);
        });
        assertThat(result.debtorIds()).containsExactly(found);
        assertThat(result.toString()).doesNotContain(key(1));
    }

    @Test
    void withoutAnonymizedDebtorsTheRowsAreNotRead() {
        when(anonymized.anonymizedKeysSince(eq(creditorId), any())).thenReturn(List.of());

        SubjectRecheck.Found result = recheck.recheck(batch(STARTED));

        assertThat(result.ran()).isTrue();
        assertThat(result.any()).isFalse();
        verify(rows, never()).findByBatchIdAndTitleKeyIn(any(), anyCollection());
    }

    @Test
    void keysAreSearchedInChunks() {
        List<AnonymizedKey> many = IntStream.range(0, 1_200)
                .mapToObj(i -> new AnonymizedKey(UUID.randomUUID(), Kind.TITLE, key(i))).toList();
        when(anonymized.anonymizedKeysSince(eq(creditorId), any())).thenReturn(many);
        List<Integer> sizes = new ArrayList<>();
        when(rows.findByBatchIdAndTitleKeyIn(eq(batchId), anyCollection())).thenAnswer(invocation -> {
            sizes.add(invocation.<Collection<String>>getArgument(1).size());
            return List.of();
        });

        recheck.recheck(batch(STARTED));

        verify(rows, times(3)).findByBatchIdAndTitleKeyIn(eq(batchId), anyCollection());
        assertThat(sizes).containsExactly(SubjectRecheck.KEY_CHUNK, SubjectRecheck.KEY_CHUNK, 200);
    }

    @Test
    void slackBelowTheFloorIsRefusedAtStartupAndMissingSlackFallsBackToOneHour() {
        // folga curta deixaria a anonimização iniciada antes do lote escapar de novo (SEG-20261130-05)
        assertThatThrownBy(() -> new IngestionProperties(null, 0, 0, 0, null, 0, null, null, 0, 0, Duration.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IngestionProperties(null, 0, 0, 0, null, 0, null, null, 0, 0, Duration.ofMinutes(4), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(IngestionProperties.defaults().subjectRecheckSlack()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void stalledBatchLimitBelowTheFloorIsRefusedAndMissingFallsBackToTwoHours() {
        // abaixo das novas tentativas do job, a varredura encerraria lote que ainda vai rodar (decisão 1627)
        assertThatThrownBy(() -> new IngestionProperties(null, 0, 0, 0, null, 0, null, null, 0, 0, null,
                Duration.ofMinutes(29))).isInstanceOf(IllegalArgumentException.class);
        assertThat(IngestionProperties.defaults().stalledBatchAfter()).isEqualTo(Duration.ofHours(2));
    }

    private ImportBatch batch(Instant startedAt) {
        ImportBatch batch = mock(ImportBatch.class);
        when(batch.getId()).thenReturn(batchId);
        when(batch.getCreditorId()).thenReturn(creditorId);
        when(batch.getStartedAt()).thenReturn(startedAt);
        return batch;
    }

    private ImportBatchRow row(String externalId, long rowNumber, String key) {
        ImportBatchRow row = ImportBatchRow.registered(batchId, externalId, rowNumber);
        row.assignTitleKey(key);
        return row;
    }

    private static String key(int seed) {
        return "%064x".formatted(seed);
    }
}
