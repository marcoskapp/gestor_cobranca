import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeUser } from '../../../../testing/auth-fixtures';
import { AuthenticatedUser } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { provideAppLocale } from '../../../core/config/app-locale';
import { NotificationService } from '../../../core/notification/notification.service';
import { ImportBatchView } from '../data/ingestion.models';
import { previewBatch } from '../review/review.fixtures';
import { BatchDetail } from './batch-detail';

const tick = (ms = 0) => new Promise((r) => setTimeout(r, ms));

describe('BatchDetail', () => {
  let http: HttpTestingController;
  let permissions: string[];
  const user = signal<AuthenticatedUser>(fakeUser({ permissions: ['IMPORT_VIEW'] }));

  beforeEach(() => {
    permissions = ['IMPORT_VIEW', 'IMPORT_EXECUTE', 'DEBTOR_SENSITIVE_VIEW'];
    TestBed.configureTestingModule({
      imports: [BatchDetail],
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: NotificationService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
        {
          provide: AuthService,
          useValue: {
            user,
            hasPermission: (p: string) => permissions.includes(p),
            hasAnyPermission: (ps: string[]) => ps.some((p) => permissions.includes(p)),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function render(batch: ImportBatchView): Promise<ComponentFixture<BatchDetail>> {
    const fixture = TestBed.createComponent(BatchDetail);
    fixture.componentRef.setInput('id', batch.id);
    for (let i = 0; i < 4; i++) {
      fixture.detectChanges();
      await tick();
      for (const req of http.match(() => true)) {
        if (req.request.url === `/api/v1/ingestion/batches/${batch.id}`) req.flush(batch);
        else if (req.request.url.includes('/issues')) req.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
        else req.flush(null);
      }
    }
    fixture.detectChanges();
    return fixture;
  }

  const buttons = (f: ComponentFixture<BatchDetail>) => [...(f.nativeElement as HTMLElement).querySelectorAll('button')].map((b) => b.textContent ?? '');

  it('arquivo disponível: quem vê dado sensível baixa o original', async () => {
    const fixture = await render(previewBatch({ status: 'FAILED', mode: 'IMPORT', fileName: 'carteira.csv' }));
    expect(buttons(fixture).some((t) => t.includes('Arquivo original'))).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="batch-file-on-hold"]')).toBeNull();
  });

  it('arquivo retido (reconferência do titular pendente): sem o download, com o motivo', async () => {
    const fixture = await render(previewBatch({ status: 'FAILED', mode: 'IMPORT', fileName: 'carteira.csv', fileOnHold: true }));
    expect(buttons(fixture).some((t) => t.includes('Arquivo original'))).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="batch-file-on-hold"]')!.textContent).toContain(
      'titular com dados eliminados',
    );
  });
});
