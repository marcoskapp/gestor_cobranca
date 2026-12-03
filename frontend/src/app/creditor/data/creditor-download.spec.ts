import { HttpParams, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { toApiError } from '../../core/http/problem';
import { FileDownloadService } from '../../shared/data/file-download';
import { sha256Hex } from '../../shared/util/hash';
import { CreditorVerifiedDownload } from './creditor-download';

const CONTENT = 'id_movimento;tipo_movimento\n';

async function hashOf(text: string): Promise<string> {
  return sha256Hex(await new Blob([text]).arrayBuffer());
}

/** Download do portal do credor em modo estrito (RS-136): sem o cabeçalho `X-Content-SHA256`, nada é salvo. */
describe('download conferido do portal do credor', () => {
  let downloads: CreditorVerifiedDownload;
  let http: HttpTestingController;
  let save: ReturnType<typeof vi.fn<(blob: Blob, name: string) => void>>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    downloads = TestBed.inject(CreditorVerifiedDownload);
    http = TestBed.inject(HttpTestingController);
    save = vi.fn<(blob: Blob, name: string) => void>();
    vi.spyOn(TestBed.inject(FileDownloadService), 'saveBlob').mockImplementation(save);
  });

  afterEach(() => http.verify());

  it('arquivo listado: confere com o código mostrado e com o cabeçalho, e salva', async () => {
    const hash = await hashOf(CONTENT);
    const done = firstValueFrom(downloads.fetch('/api/creditor/v1/x', hash.toUpperCase(), 'a.csv'));
    http.expectOne('/api/creditor/v1/x').flush(new Blob([CONTENT]), { headers: { 'X-Content-SHA256': hash } });
    expect(await done).toEqual({ verified: true, fileName: 'a.csv', sha256: hash });
    expect(save).toHaveBeenCalledOnce();
  });

  it('arquivo listado sem o cabeçalho: não salva, mesmo com o conteúdo certo', async () => {
    const hash = await hashOf(CONTENT);
    const done = firstValueFrom(downloads.fetch('/api/creditor/v1/x', hash, 'a.csv'));
    http.expectOne('/api/creditor/v1/x').flush(new Blob([CONTENT]));
    expect(await done).toEqual({ verified: false });
    expect(save).not.toHaveBeenCalled();
  });

  it('arquivo listado com cabeçalho diferente do código mostrado: não salva', async () => {
    const hash = await hashOf(CONTENT);
    const done = firstValueFrom(downloads.fetch('/api/creditor/v1/x', hash, 'a.csv'));
    http.expectOne('/api/creditor/v1/x').flush(new Blob([CONTENT]), { headers: { 'X-Content-SHA256': 'b'.repeat(64) } });
    expect((await done).verified).toBe(false);
    expect(save).not.toHaveBeenCalled();
  });

  it('arquivo gerado na hora: confere o conteúdo com o cabeçalho e salva com o nome do servidor', async () => {
    const hash = await hashOf(CONTENT);
    const done = firstValueFrom(downloads.fetchGenerated('/api/creditor/v1/y', 'padrao.csv', new HttpParams().set('from', '2026-11-01')));
    const req = http.expectOne((r) => r.url === '/api/creditor/v1/y');
    expect(req.request.params.get('from')).toBe('2026-11-01');
    req.flush(new Blob([CONTENT]), {
      headers: { 'X-Content-SHA256': hash, 'Content-Disposition': 'attachment; filename="conciliacao-2026-11-01-a-2026-11-30.csv"' },
    });
    expect(await done).toEqual({ verified: true, fileName: 'conciliacao-2026-11-01-a-2026-11-30.csv', sha256: hash });
    expect(save).toHaveBeenCalledWith(expect.any(Blob), 'conciliacao-2026-11-01-a-2026-11-30.csv');
  });

  it('arquivo gerado na hora sem o cabeçalho, ou com conteúdo alterado: não salva', async () => {
    const first = firstValueFrom(downloads.fetchGenerated('/api/creditor/v1/y', 'a.csv'));
    http.expectOne('/api/creditor/v1/y').flush(new Blob([CONTENT]));
    expect(await first).toEqual({ verified: false });

    const second = firstValueFrom(downloads.fetchGenerated('/api/creditor/v1/y', 'a.csv'));
    http.expectOne('/api/creditor/v1/y').flush(new Blob(['conteúdo alterado']), { headers: { 'X-Content-SHA256': await hashOf(CONTENT) } });
    expect(await second).toEqual({ verified: false });
    expect(save).not.toHaveBeenCalled();
  });

  it('recusa do servidor (Problem Details em Blob): a tela recebe o código', async () => {
    const done = firstValueFrom(downloads.fetchGenerated('/api/creditor/v1/y', 'a.csv')).catch((e: unknown) => e);
    http.expectOne('/api/creditor/v1/y').flush(new Blob([JSON.stringify({ code: 'reconciliation.too_large', detail: 'x' })]),
      { status: 422, statusText: 'Unprocessable Entity' });
    const error = toApiError(await done);
    expect(error.status).toBe(422);
    expect(error.code).toBe('reconciliation.too_large');
    expect(save).not.toHaveBeenCalled();
  });
});
