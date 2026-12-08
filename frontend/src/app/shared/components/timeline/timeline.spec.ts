import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Timeline, TimelineItem } from './timeline';

@Component({
  imports: [Timeline, TimelineItem],
  template: `
    <app-timeline label="Fatos de dezembro de 2026">
      <li app-timeline-item date="2026-12-08" icon="cash-coin">Pagamento recebido pela assessoria</li>
      <li app-timeline-item date="2026-12-01" icon="headset">Devedor atendido pela assessoria</li>
    </app-timeline>
  `,
})
class Host {}

/** Linha do tempo: lista ordenada válida, data em `<time datetime>` e ícone só decorativo. */
describe('app-timeline', () => {
  it('é uma lista ordenada com o nome, a data legível e o ícone escondido do leitor de tela', async () => {
    const fixture = TestBed.createComponent(Host);
    await fixture.whenStable();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const list = root.querySelector('ol')!;
    expect(list.getAttribute('aria-label')).toBe('Fatos de dezembro de 2026');
    const items = [...list.children];
    expect(items.map((i) => i.tagName)).toEqual(['LI', 'LI']);
    const time = items[0]!.querySelector('time')!;
    expect(time.getAttribute('datetime')).toBe('2026-12-08');
    expect(time.textContent?.trim()).toBe('08/12/2026');
    expect(items[0]!.querySelector('app-icon')!.getAttribute('aria-hidden')).toBe('true');
    expect(items[0]!.textContent).toContain('Pagamento recebido pela assessoria');
    // o item recebe o foco por programa (primeiro item novo depois de "Carregar mais"), sem entrar na ordem do Tab
    expect(items[0]!.getAttribute('tabindex')).toBe('-1');
  });
});
