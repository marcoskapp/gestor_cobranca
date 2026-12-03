import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, from, map, switchMap, throwError } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { problemFromBlob } from '../../core/http/problem';
import { FileDownloadService, fileNameFrom } from '../../shared/data/file-download';
import { sha256Hex } from '../../shared/util/hash';

const SHA256_HEX = /^[0-9a-f]{64}$/;

/** Resultado do download conferido: o nome salvo e o código de integridade só quando conferiu. */
export interface CreditorDownloadResult {
  verified: boolean;
  /** Nome do arquivo salvo (só quando conferiu). */
  fileName?: string;
  /** SHA-256 do conteúdo salvo (só quando conferiu). */
  sha256?: string;
}

/** Cabeçalho `X-Content-SHA256` normalizado, ou `null` quando ausente ou fora do formato (64 hexadecimais). */
function headerHash(response: HttpResponse<Blob>): string | null {
  const header = (response.headers.get('X-Content-SHA256') ?? '').trim().toLowerCase();
  return SHA256_HEX.test(header) ? header : null;
}

/**
 * Download do portal do credor com conferência do código de integridade em modo estrito (RS-136): baixa (o servidor
 * registra o download), calcula o SHA-256 do conteúdo e só salva se conferir com o cabeçalho `X-Content-SHA256`, que é
 * obrigatório — sem ele, o arquivo não é salvo. Para arquivo já listado na tela (`fetch`), o conteúdo também tem de
 * conferir com o código mostrado; para arquivo gerado na hora (`fetchGenerated`, sem código prévio), basta conferir
 * com o cabeçalho.
 */
@Injectable({ providedIn: 'root' })
export class CreditorVerifiedDownload {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);

  /** Arquivo com código de integridade conhecido (mostrado na tela antes do download). */
  fetch(url: string, expectedSha256: string, fallbackName: string): Observable<CreditorDownloadResult> {
    const expected = expectedSha256.toLowerCase();
    return this.verified(url, fallbackName, undefined, (actual, header) => actual === expected && header === expected);
  }

  /** Arquivo gerado na hora: sem código prévio, o conteúdo tem de conferir com o cabeçalho (obrigatório). */
  fetchGenerated(url: string, fallbackName: string, params?: HttpParams): Observable<CreditorDownloadResult> {
    return this.verified(url, fallbackName, params, (actual, header) => actual === header);
  }

  private verified(
    url: string,
    fallbackName: string,
    params: HttpParams | undefined,
    matches: (actual: string, header: string) => boolean,
  ): Observable<CreditorDownloadResult> {
    return this.http.get(url, { observe: 'response', responseType: 'blob', params, context: silentErrorContext() }).pipe(
      // a recusa (Problem Details) chega como Blob: converte para a tela ler o código
      catchError((err: unknown) => from(problemFromBlob(err)).pipe(switchMap((e) => throwError(() => e)))),
      switchMap((response) => {
        const blob = response.body ?? new Blob();
        const name = fileNameFrom(response) ?? fallbackName;
        const header = headerHash(response);
        return from(blob.arrayBuffer().then((buffer) => sha256Hex(buffer))).pipe(
          map((actual): CreditorDownloadResult => {
            // sem o cabeçalho não há o que conferir: o arquivo não é salvo
            if (header === null || !matches(actual, header)) {
              return { verified: false };
            }
            this.files.saveBlob(blob, name);
            return { verified: true, fileName: name, sha256: actual };
          }),
        );
      }),
    );
  }
}
