import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { jargonIn } from '../../../core/onboarding/manual/content-rules';
import {
  COMPANY_QUALIFICATION_ERROR_LABELS,
  CompanyQualificationApi,
  QUALIFICATION_REASON_LABELS,
  QUALIFICATION_STATUS,
  VERIFICATION_COMBINATIONS,
  VERIFICATION_KINDS,
  VERIFICATION_KIND_LABELS,
  VERIFICATION_RESULT_LABELS,
  VERIFICATION_SOURCE_LABELS,
  daysBefore,
  reputationText,
} from './company-qualification';

describe('qualificação do devedor PJ: regras e textos', () => {
  it('combinações do contrato: tipo → fontes e resultados', () => {
    expect(VERIFICATION_KINDS).toEqual(['REGISTRATION_STATUS', 'ADDRESS', 'PHONE', 'COMMERCIAL_PRESENCE', 'REPUTATION']);
    expect(VERIFICATION_COMBINATIONS.REGISTRATION_STATUS.sources).toEqual(['RECEITA_FEDERAL', 'COMMERCIAL_REGISTRY']);
    expect(VERIFICATION_COMBINATIONS.PHONE.sources).toEqual(VERIFICATION_COMBINATIONS.ADDRESS.sources);
    expect(VERIFICATION_COMBINATIONS.COMMERCIAL_PRESENCE.sources).not.toContain('RECEITA_FEDERAL');
    expect(VERIFICATION_COMBINATIONS.REPUTATION).toEqual({ sources: ['RECLAME_AQUI'], results: ['RECORDED', 'NOT_FOUND'] });
    expect(VERIFICATION_COMBINATIONS.COMMERCIAL_PRESENCE.results).toEqual(['FOUND', 'PERMANENTLY_CLOSED', 'NOT_FOUND']);
  });

  it('todo código tem texto para o usuário, sem códigos internos', () => {
    const texts = [
      ...Object.values(VERIFICATION_KIND_LABELS),
      ...Object.values(VERIFICATION_SOURCE_LABELS),
      ...Object.values(VERIFICATION_RESULT_LABELS),
      ...Object.values(QUALIFICATION_STATUS).map((s) => s.label),
      ...Object.values(QUALIFICATION_REASON_LABELS),
      ...Object.values(COMPANY_QUALIFICATION_ERROR_LABELS),
    ];
    for (const t of texts) {
      expect(jargonIn(t), t).toBeNull();
    }
    for (const kind of VERIFICATION_KINDS) {
      for (const s of VERIFICATION_COMBINATIONS[kind].sources) {
        expect(VERIFICATION_SOURCE_LABELS[s], s).toBeTruthy();
      }
      for (const r of VERIFICATION_COMBINATIONS[kind].results) {
        expect(VERIFICATION_RESULT_LABELS[r], r).toBeTruthy();
      }
    }
  });

  it('janela de 180 dias atravessa meses e anos', () => {
    expect(daysBefore('2026-12-02', 180)).toBe('2026-06-05');
    expect(daysBefore('2026-03-01', 1)).toBe('2026-02-28');
    expect(daysBefore('2027-01-10', 15)).toBe('2026-12-26');
  });

  it('reputação: nota com vírgula e volume, só quando registrada', () => {
    expect(reputationText({ result: 'RECORDED', reputationScore: 7.5, complaintCount: 1234 })).toBe('Nota 7,5 · 1.234 reclamações');
    expect(reputationText({ result: 'RECORDED', reputationScore: 8, complaintCount: 1 })).toBe('Nota 8,0 · 1 reclamação');
    expect(reputationText({ result: 'NOT_FOUND', reputationScore: null, complaintCount: null })).toBeNull();
  });
});

describe('CompanyQualificationApi', () => {
  let http: HttpTestingController;
  let api: CompanyQualificationApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(CompanyQualificationApi);
  });

  afterEach(() => http.verify());

  it('usa as rotas do contrato', () => {
    api.ofDebtor('d-1').subscribe();
    http.expectOne({ method: 'GET', url: '/api/v1/debtors/d-1/company-qualification' }).flush({});
    api
      .record('d-1', { kind: 'ADDRESS', source: 'COMPANY_WEBSITE', result: 'MATCHES', verifiedOn: '2026-12-02', note: null, reputationScore: null, complaintCount: null })
      .subscribe();
    const post = http.expectOne({ method: 'POST', url: '/api/v1/debtors/d-1/company-qualification/verifications' });
    expect(post.request.body).toMatchObject({ kind: 'ADDRESS', source: 'COMPANY_WEBSITE', result: 'MATCHES' });
    post.flush({});
    api.settings().subscribe();
    http.expectOne({ method: 'GET', url: '/api/v1/company-qualification/settings' }).flush({});
    api.registerLegalBasis({ legalBasis: 'CREDIT_PROTECTION', reference: null }).subscribe();
    http.expectOne({ method: 'PUT', url: '/api/v1/company-qualification/settings/legal-basis' }).flush({});
    api.removeLegalBasis().subscribe();
    http.expectOne({ method: 'DELETE', url: '/api/v1/company-qualification/settings/legal-basis' }).flush({});
  });
});
