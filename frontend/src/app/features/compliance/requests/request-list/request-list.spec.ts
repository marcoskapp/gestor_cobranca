import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeUser } from '../../../../../testing/auth-fixtures';
import { AuthenticatedUser } from '../../../../core/auth/auth.models';
import { AuthService } from '../../../../core/auth/auth.service';
import { PageResponse } from '../../../../shared/models/page';
import { DataSubjectRequestView } from '../../data/compliance.models';
import { RequestList, toQueueFilter } from './request-list';

const BASE = '/api/v1/compliance/data-subject-requests';

function page(content: DataSubjectRequestView[], total = content.length): PageResponse<DataSubjectRequestView> {
  return { content, page: 0, size: 20, totalElements: total, totalPages: 1 };
}

const overdue: DataSubjectRequestView = {
  id: 'q-1',
  type: 'ANONYMIZATION',
  channel: 'EMAIL',
  status: 'IN_PROGRESS',
  debtorId: 'd-1',
  requesterName: 'Carlos Lima',
  maskedDocument: '***.211.306-**',
  maskedContact: null,
  details: null,
  receivedAt: '2026-09-01T12:00:00Z',
  dueAt: '2026-09-16T12:00:00Z',
  overdue: true,
  assignedTo: null,
  identityVerifiedAt: null,
  identityVerifiedBy: null,
  executedAt: null,
  completedAt: null,
  responseSummary: null,
  hasResultFile: false,
  resultSha256: null,
};

describe('RequestList', () => {
  let http: HttpTestingController;
  const user = signal<AuthenticatedUser>(fakeUser({ permissions: ['DATA_SUBJECT_REQUEST_MANAGE'] }));

  beforeEach(() => {
    user.set(fakeUser({ permissions: ['DATA_SUBJECT_REQUEST_MANAGE'], allCreditors: true }));
    TestBed.configureTestingModule({
      imports: [RequestList],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: { user, hasPermission: () => true, hasAnyPermission: () => true },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function flushCounters(): void {
    for (const req of http.match((r) => r.url === BASE && r.params.get('size') === '1')) {
      req.flush(page([], req.request.params.get('overdue') ? 4 : 1));
    }
  }

  async function render(): Promise<ComponentFixture<RequestList>> {
    const fixture = TestBed.createComponent(RequestList);
    fixture.detectChanges();
    flushCounters();
    return fixture;
  }

  it('lista a fila com o atraso destacado e os indicadores', async () => {
    const fixture = await render();
    http.expectOne((r) => r.url === BASE && r.params.get('size') === '20').flush(page([overdue]));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('td .cmp-due--late')?.textContent).toContain('Em atraso há');
    expect(el.textContent).toContain('Anonimização ou eliminação');
    expect(el.textContent).toContain('***.211.306-**');
    expect(el.querySelector('.cmp-kpi__value.cmp-due--late')?.textContent?.trim()).toBe('4');
  });

  it('busca por documento no corpo do POST /lookup, nunca na URL', async () => {
    const fixture = await render();
    http.expectOne((r) => r.url === BASE && r.params.get('size') === '20').flush(page([]));
    const input = fixture.nativeElement.querySelector('input[formcontrolname="document"]') as HTMLInputElement;
    input.value = '529.982.247-25';
    input.dispatchEvent(new Event('input'));
    await new Promise((resolve) => setTimeout(resolve, 350));
    fixture.detectChanges();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/lookup?page=0&size=20` });
    expect(req.request.body).toEqual({ document: '52998224725' });
    expect(req.request.urlWithParams).not.toContain('52998224725');
    req.flush(page([overdue]));
  });

  it('sem acesso a todos os credores explica a restrição e não consulta a fila', async () => {
    user.set(fakeUser({ permissions: ['DATA_SUBJECT_REQUEST_MANAGE'], allCreditors: false }));
    const fixture = await render();
    fixture.detectChanges();
    http.expectNone((r) => r.url === BASE);
    expect(fixture.nativeElement.textContent).toContain('exige acesso a todos os credores');
  });

  it('filtrada pelo titular (`?devedor=`), consulta só os pedidos dele, mesmo sem acesso a todos os credores', async () => {
    user.set(fakeUser({ permissions: ['DATA_SUBJECT_REQUEST_MANAGE'], allCreditors: false }));
    const fixture = TestBed.createComponent(RequestList);
    fixture.componentInstance['filters'].patchValue({ debtor: 'd-1' });
    fixture.detectChanges();
    await new Promise((resolve) => setTimeout(resolve, 350));
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === BASE && r.params.get('debtorId') === 'd-1');
    req.flush(page([overdue]));
    for (const names of http.match((r) => r.url.includes('/debtors'))) {
      names.flush([{ id: 'd-1', name: 'Carlos Lima' }]);
    }
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Solicitações do titular');
    expect(fixture.nativeElement.textContent).not.toContain('exige acesso a todos os credores');
  });
});

describe('filtro da fila de solicitações por documento', () => {
  const base = { status: '', type: '', overdue: false };

  it('CNPJ alfanumérico completo vai na forma canônica, com as letras (issue #41)', () => {
    // CNPJ alfanumérico fictício cujos dígitos, sem as letras, formariam um CPF válido: as letras nunca somem
    expect(toQueueFilter({ ...base, document: '93T7B46950S490' }).document).toBe('93T7B46950S490');
    expect(toQueueFilter({ ...base, document: '12.abc.345/01de-35' })).toMatchObject({ document: '12ABC34501DE35', incomplete: false });
    expect(toQueueFilter({ ...base, document: '529.982.247-25' }).document).toBe('52998224725');
  });

  it('documento incompleto ou com dígito verificador errado não consulta', () => {
    expect(toQueueFilter({ ...base, document: '12ABC34501DE36' })).toMatchObject({ document: null, incomplete: true, alphanumeric: true });
    expect(toQueueFilter({ ...base, document: '12ABC34501DE3A' })).toMatchObject({ document: null, incomplete: true });
    expect(toQueueFilter({ ...base, document: '12.ABC.345' })).toMatchObject({ document: null, incomplete: true });
    expect(toQueueFilter({ ...base, document: '' })).toMatchObject({ document: null, incomplete: false, alphanumeric: false });
    expect(toQueueFilter({ ...base, document: '529.982.247-24' })).toMatchObject({ incomplete: true, alphanumeric: false });
  });
});
