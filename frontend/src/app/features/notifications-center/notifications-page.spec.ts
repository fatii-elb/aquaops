import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY, STREAM_TICKET_PROVIDER } from '../../core/notification-stream';
import { ZONES, counts, dto, page, sample } from './notification.fixtures';
import { NotificationsPage } from './notifications-page';

class FakeSource {
  onopen: ((e: Event) => void) | null = null;
  onerror: ((e: Event) => void) | null = null;
  onmessage: ((e: MessageEvent) => void) | null = null;
  readyState = 1;
  close(): void {}
  push(data: unknown): void {
    this.onmessage?.({ data: JSON.stringify(data), lastEventId: '' } as MessageEvent);
  }
}

const NOW = Date.now();
const iso = (offsetMs: number) => new Date(NOW + offsetMs).toISOString();
const LIST = '/api/notifications';
const SUMMARY = counts({ total: 4, unread: 3, read: 1, critical: 1, criticalUnread: 1 });

describe('NotificationsPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<NotificationsPage>;
  let el: HTMLElement;
  let source: FakeSource;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] });
    source = new FakeSource();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  function setup(queryKey: string | null = null): void {
    TestBed.configureTestingModule({
      imports: [NotificationsPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { username: 'alice', hasAnyRole: () => true, logout() {} } },
        { provide: EVENT_SOURCE_FACTORY, useValue: () => source },
        { provide: STREAM_TICKET_PROVIDER, useValue: () => of('t') },
        ...(queryKey ? [{ provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({ n: queryKey })) } }] : []),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(NotificationsPage);
    el = fixture.nativeElement;
    fixture.detectChanges();
  }

  const isList = (r: { url: string; params: { get(k: string): string | null } }) => r.url === LIST && r.params.get('size') !== '5' && r.params.get('incidentId') === null;

  /** Répond aux requêtes en attente : zones, résumé, aperçu de la cloche, liste. */
  function respond(list: unknown = page(sample(iso)), summary: unknown = SUMMARY): TestRequest[] {
    const listReqs: TestRequest[] = [];
    vi.advanceTimersByTime(300); // résumé relu après un court délai
    const known = (r: { url: string }) => r.url === '/api/assets/zones' || r.url === LIST || r.url === `${LIST}/summary`;
    for (const req of http.match((r) => known(r) && (r.url !== LIST || r.params.get('incidentId') === null))) {
      const r = req.request;
      if (r.url === '/api/assets/zones') req.flush(ZONES);
      else if (r.url === `${LIST}/summary`) req.flush(summary as object);
      else if (r.url === LIST && r.params.get('size') === '5') req.flush(page(sample(iso)));
      else if (isList(r)) {
        listReqs.push(req);
        if (list && typeof list === 'object' && 'fail' in list) req.flush({}, { status: (list as { fail: number }).fail, statusText: 'erreur' });
        else req.flush(list as object);
      }
    }
    fixture.detectChanges();
    return listReqs;
  }

  /** Dernière requête de liste envoyée (après un changement de filtre). Les requêtes lues sont retirées de l'attente. */
  const lastList = () => {
    const reqs = http.match((r) => isList(r));
    return reqs[reqs.length - 1];
  };

  const q = <T extends Element = HTMLElement>(sel: string) => el.querySelector<T>(sel);
  const all = (sel: string) => Array.from(el.querySelectorAll<HTMLElement>(sel));
  const items = () => all('[data-testid="notification-item"]');
  const click = (sel: string) => {
    q(sel)!.click();
    fixture.detectChanges();
  };
  const choose = (sel: string, value: string) => {
    const select = q<HTMLSelectElement>(sel)!;
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  };
  const type = (sel: string, value: string) => {
    const input = q<HTMLInputElement>(sel)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const kpi = (name: string) => q(`[data-testid="kpi-${name}"]`)!.textContent!.trim();

  /* ---------------- consultation ---------------- */

  it('affiche les notifications du service et les indicateurs du résumé', () => {
    setup();
    respond();
    expect(items()).toHaveLength(4);
    expect(items()[0].textContent).toContain('Incident #37 clos');
    expect(kpi('total')).toBe('4');
    expect(kpi('unread')).toBe('3');
    expect(kpi('critical')).toBe('1');
    expect(kpi('read')).toBe('1');
    expect(q('[data-testid="result-count"]')!.textContent).toContain('4 résultats');
  });

  it('regroupe par période : aujourd’hui puis hier', () => {
    setup();
    respond();
    const headings = all('h3, h2').map((h) => h.textContent!.trim()).join(' | ');
    expect(headings).toMatch(/Aujourd'hui.*Hier/);
  });

  it('affiche un squelette de chargement avant la réponse', () => {
    setup();
    expect(q('[data-testid="state-loading"]')).not.toBeNull();
  });

  it('affiche un état vide explicite quand aucune notification n’existe', () => {
    setup();
    respond(page([]), counts());
    expect(q('[data-testid="state-empty"]')!.textContent).toContain('Aucune notification');
  });

  it('affiche l’erreur avec Réessayer quand rien n’est chargé, puis recharge', () => {
    setup();
    respond({ fail: 503 });
    expect(q('[data-testid="state-error"]')).not.toBeNull();
    click('[data-testid="state-retry"]');
    respond();
    expect(items()).toHaveLength(4);
  });

  it('conserve les notifications affichées quand une actualisation échoue', () => {
    setup();
    respond();
    click('[data-testid="refresh"]');
    respond({ fail: 500 });
    expect(items()).toHaveLength(4);
    expect(q('[data-testid="history-error"]')).not.toBeNull();
  });

  it('affiche une notification reçue en direct sans recharger', () => {
    setup();
    respond();
    source.onopen?.(new Event('open'));
    source.push(dto({ id: 200, severity: 'CRITICAL', title: 'Nouvel incident #50', occurredAt: iso(0) }));
    fixture.detectChanges();
    expect(items()[0].textContent).toContain('Nouvel incident #50');
    expect(kpi('unread')).toBe('4');
    expect(kpi('critical')).toBe('2');
    expect(q('[data-testid="live-on"]')).not.toBeNull();
  });

  it('signale l’interruption du temps réel sans perdre les données', () => {
    setup();
    respond();
    source.onopen?.(new Event('open'));
    fixture.detectChanges();
    expect(q('[data-testid="offline-banner"]')).toBeNull();
    source.readyState = 0;
    source.onerror?.(new Event('error'));
    fixture.detectChanges();
    expect(q('[data-testid="offline-banner"]')).not.toBeNull();
    expect(items()).toHaveLength(4);
  });

  /* ---------------- filtres envoyés au service ---------------- */

  it('la recherche, les onglets et les listes déroulantes interrogent le service', () => {
    setup();
    respond();
    type('[data-testid="search"]', 'pompe');
    expect(lastList().request.params.get('q')).toBe('pompe');
    click('[data-tab="unread"]');
    expect(lastList().request.params.get('read')).toBe('false');
    choose('[data-testid="filter-category"]', 'ANOMALY_DETECTED');
    expect(lastList().request.params.get('type')).toBe('ANOMALY_DETECTED');
    choose('[data-testid="filter-severity"]', 'unknown');
    expect(lastList().request.params.get('severity')).toBe('UNKNOWN');
    choose('[data-testid="filter-zone"]', '2');
    expect(lastList().request.params.get('zoneId')).toBe('2');
    choose('[data-testid="filter-period"]', '7d');
    const last = lastList();
    expect(last.request.params.get('from')).not.toBeNull();
    expect(all('[data-testid="chip"]')).toHaveLength(6);
    last.flush(page([sample(iso)[1]]));
    fixture.detectChanges();
    expect(items()).toHaveLength(1);
  });

  it('aucun résultat : message dédié et réinitialisation des filtres', () => {
    setup();
    respond();
    type('[data-testid="search"]', 'introuvable');
    respond(page([]));
    expect(q('[data-testid="state-empty"]')!.textContent).toContain('Aucun résultat');
    click('[data-testid="reset-filters"]');
    const req = lastList();
    expect(req.request.params.get('q')).toBeNull();
    req.flush(page(sample(iso)));
    fixture.detectChanges();
    expect(items()).toHaveLength(4);
  });

  it('un clic sur un indicateur applique le filtre correspondant', () => {
    setup();
    respond();
    click('[data-kpi="critical"]');
    expect(lastList().request.params.get('severity')).toBe('CRITICAL');
    click('[data-kpi="unread"]');
    const req = lastList().request;
    expect(req.params.get('read')).toBe('false');
    expect(req.params.get('severity')).toBeNull();
  });

  it('inverse le tri chronologique', () => {
    setup();
    respond();
    click('[data-testid="toggle-order"]');
    expect(lastList().request.params.get('sort')).toBe('occurredAt,asc');
  });

  it('pagine côté service', () => {
    setup();
    respond(page(sample(iso), 45));
    expect(q('[data-testid="pagination-info"]')).not.toBeNull();
    click('[data-testid="pagination-next"]');
    expect(lastList().request.params.get('page')).toBe('1');
  });

  /* ---------------- détail ---------------- */

  it('affiche le détail : criticité, zone, incident, anomalie, événement d’origine et historique', () => {
    setup();
    respond();
    items().find((i) => i.dataset['key'] === '101')!.click();
    fixture.detectChanges();
    http.expectOne(`${LIST}/101`).flush(dto({ ...sample(iso)[3], payload: '{"eventVersion":"1"}' }));
    http.expectOne((r) => r.url === LIST && r.params.get('incidentId') === '42').flush(page([sample(iso)[3], sample(iso)[2]]));
    fixture.detectChanges();
    expect(q('[data-testid="detail-message"]')!.textContent).toContain('priorité critique');
    expect(q('[data-testid="detail-zone"]')!.textContent).toContain('Zone Est');
    expect(q('[data-testid="detail-incident-id"]')!.textContent).toContain('#42 · Ouvert');
    expect(q('[data-testid="detail-anomaly-id"]')!.textContent).toContain('anom-42');
    expect(q('[data-testid="detail-source"]')!.textContent).toContain('Service des incidents');
    expect(q('[data-testid="action-incident"]')!.getAttribute('href')).toBe('/incidents/42');
    expect(q('[data-testid="detail-payload"]')!.textContent).toContain('eventVersion');
    const related = all('[data-testid="related"] button');
    expect(related).toHaveLength(1);
    expect(related[0].textContent).toContain('Incident #42 affecté');
  });

  it('une anomalie affiche sa source et le lien vers Alertes & Anomalies, sans lien d’incident', () => {
    setup();
    respond();
    items().find((i) => i.dataset['key'] === '103')!.click();
    fixture.detectChanges();
    http.expectOne(`${LIST}/103`).flush(sample(iso)[1]);
    fixture.detectChanges();
    expect(q('[data-testid="detail-source"]')!.textContent).toContain('Service de détection');
    expect(q('[data-testid="action-incident"]')).toBeNull();
    expect(q('[data-testid="action-anomaly"]')).not.toBeNull();
  });

  it('ouvre directement la notification demandée depuis la cloche, même hors de la page courante', () => {
    setup('999');
    respond();
    http.expectOne(`${LIST}/999`).flush(dto({ id: 999, title: 'Ancienne notification' }));
    fixture.detectChanges();
    expect(q('[data-testid="notification-detail"]')!.textContent).toContain('Ancienne notification');
  });

  it('se déplace au clavier avec les flèches', () => {
    setup();
    respond();
    items()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    http.match((r) => r.url.startsWith(`${LIST}/`));
    expect(q('[data-testid="notification-detail"]')).not.toBeNull();
  });

  /* ---------------- lecture ---------------- */

  it('marque une notification comme lue puis non lue, depuis la liste', () => {
    setup();
    respond();
    const toggle = () => items().find((i) => i.dataset['key'] === '103')!.parentElement!.querySelector<HTMLElement>('[data-testid="toggle-read"]')!;
    toggle().click();
    fixture.detectChanges();
    const put = http.expectOne(`${LIST}/103/read`);
    expect(put.request.method).toBe('PUT');
    put.flush(dto({ id: 103, read: true }));
    expect(kpi('unread')).toBe('2');
    toggle().click();
    fixture.detectChanges();
    const del = http.expectOne(`${LIST}/103/read`);
    expect(del.request.method).toBe('DELETE');
    del.flush(dto({ id: 103 }));
    fixture.detectChanges();
    expect(kpi('unread')).toBe('3');
  });

  it('signale un échec de marquage et rétablit l’état', () => {
    setup();
    respond();
    items().find((i) => i.dataset['key'] === '103')!.parentElement!.querySelector<HTMLElement>('[data-testid="toggle-read"]')!.click();
    fixture.detectChanges();
    http.expectOne(`${LIST}/103/read`).flush({}, { status: 403, statusText: 'interdit' });
    fixture.detectChanges();
    expect(q('[data-testid="action-error"]')).not.toBeNull();
    expect(kpi('unread')).toBe('3');
  });

  it('tout marquer comme lu', () => {
    setup();
    respond();
    click('[data-testid="mark-all"]');
    http.expectOne(`${LIST}/read-all`).flush({ updated: 3 });
    fixture.detectChanges();
    expect(kpi('unread')).toBe('0');
    expect(all('[data-testid="unread-dot"]')).toHaveLength(0);
    expect(q<HTMLButtonElement>('[data-testid="mark-all"]')!.disabled).toBe(true);
  });
});
