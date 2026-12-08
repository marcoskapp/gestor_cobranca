import { TestBed } from '@angular/core/testing';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { creditorReasonOutsideRequest, creditorSuspensionDetails, SENSITIVE_REASON_TEXT } from './creditor-instructions.models';

/** Detalhes do diálogo de retomada: rótulo do motivo (nunca o código) e o motivo sensível neutro (SEG-20261207-68). */
describe('detalhes da suspensão pedida pelo credor', () => {
  const dates = () => TestBed.runInInjectionContext(() => new AppDatePipe());

  it('mostra quando e o rótulo do motivo', () => {
    const details = creditorSuspensionDetails('2026-12-07T15:00:00Z', 'DIRECT_NEGOTIATION', dates());
    expect(details.map((d) => d.label)).toEqual(['Suspenso em', 'Motivo do credor']);
    expect(details[0].value).toContain('07/12/2026');
    expect(details[1].value).toBe('Negociação direta do credor com o devedor');
  });

  it('motivo sensível (nulo do servidor ou o código) fica neutro', () => {
    expect(creditorSuspensionDetails('2026-12-07T15:00:00Z', null, dates())[1].value).toBe(SENSITIVE_REASON_TEXT);
    expect(creditorReasonOutsideRequest('DEBTOR_SITUATION')).toBe(SENSITIVE_REASON_TEXT);
  });

  it('sem suspensão, nada', () => {
    expect(creditorSuspensionDetails(null, null, dates())).toEqual([]);
  });
});
