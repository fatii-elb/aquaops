import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { EVENT_SOURCE_FACTORY } from '../../core/notification-stream';
import { INCIDENTS, RAW, ZONES } from './notification.fixtures';
import { mergeMessages } from './notification.rules';
import { NotificationsPage } from './notifications-page';

class FakeSource {
  onopen: ((e: Event) => void) | null = null;
  onerror: ((e: Event) => void) | null = null;
  onmessage: ((e: MessageEvent) => void) | null = null;
  readyState = 1;
  close(): void {}
  push(data: string): void {
    this.onmessage?.({ data } as MessageEvent);
  }
}

const CLOSED42 = 'Événement: INCIDENT_CLOSED - Incident 42 (Zone 3)';

describe('NotificationsPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<NotificationsPage>;
  let el: HTMLElement;
  let source: FakeSource;

  beforeEach(() => {
    localStorage.clear();
    source = new FakeSource();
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
        ...(queryKey ? [{ provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({ n: queryKey })) } }] : []),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(NotificationsPage);
    el = fixture.nativeElement;
    fixture.detectChanges();
  }

  /** Répond aux requêtes de l'ouverture ou d'une actualisation : historique, incidents, zones. */
  function respond(list: Parameters<TestRequest['flush']>[0] = [RAW.created42, RAW.assigned41, RAW.resolved39], incidents: Parameters<TestRequest['flush']>[0] = INCIDENTS, zones: Parameters<TestRequest['flush']>[0] = ZONES): void {
    for (const req of http.match(() => true)) {
      const url = req.request.url;
      const body = url === '/api/notifications/list' ? list : url === '/api/incidents' ? incidents : url === '/api/assets/zones' ? zones : [];
      if (body && typeof body === 'object' && 'fail' in body) {
        req.flush({}, { status: (body as { fail: number }).fail, statusText: 'erreur' });
      } else {
        req.flush(body);
      }
    }
    fixture.detectChanges();
  }

  const q = <T extends Element = HTMLElement>(sel: string) => el.querySelector<T>(sel);
  const all = (sel: string) => Array.from(el.querySelectorAll<HTMLElement>(sel));
  const items = () => all('[data-testid="notification-item"]');
  const titles = () => items().map((i) => i.querySelector('span span span')?.textContent?.trim());
  const click = (sel: string) => {
    q(sel)!.click();
    fixture.detectChanges();
  };
  const choose = (sel: string, index: number) => {
    const select = q<HTMLSelectElement>(sel)!;
    select.selectedIndex = index;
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
  const live = () => {
    source.onopen?.(new Event('open'));
    fixture.detectChanges();
  };

  /* ---------------- consultation ---------------- */

  it('affiche les notifications du service et les indicateurs calculés', () => {
    setup();
    live();
    respond();
    expect(items()).toHaveLength(3);
    expect(kpi('total')).toBe('3');
    expect(kpi('unread')).toBe('3');
    expect(kpi('critical')).toBe('1');
    expect(kpi('read')).toBe('0');
    expect(q('[data-testid="last-sync"]')).not.toBeNull();
  });

  it('range les messages sans date dans un groupe dédié, du plus récent au plus ancien', () => {
    setup();
    respond();
    expect(q('[data-group="undated"]')!.textContent).toContain('Date non fournie par le service');
    expect(titles()[0]).toContain('Incident n° 39');
  });

  it('affiche une notification reçue en direct sans recharger, avec sa date', () => {
    setup();
    live();
    respond();
    source.push(RAW.closed37);
    fixture.detectChanges();
    expect(items()).toHaveLength(4);
    expect(q('[data-group="today"]')).not.toBeNull();
    expect(kpi('unread')).toBe('4');
  });

  it('affiche un squelette de chargement avant la réponse', () => {
    setup();
    expect(q('[data-testid="state-loading"]')).not.toBeNull();
    respond();
    expect(q('[data-testid="state-loading"]')).toBeNull();
  });

  it('affiche un état vide explicite quand aucune notification n’existe', () => {
    setup();
    respond([]);
    expect(q('[data-testid="state-empty"]')!.textContent).toContain('Aucune notification');
    expect(items()).toHaveLength(0);
  });

  /* ---------------- erreurs et résilience ---------------- */

  it('affiche l’erreur de l’historique avec Réessayer quand rien n’est chargé', () => {
    setup();
    respond({ fail: 503 });
    expect(q('[data-testid="state-error"]')!.textContent).toContain('erreur');
    q('[data-testid="state-retry"]')!.click();
    respond();
    expect(q('[data-testid="state-error"]')).toBeNull();
    expect(items()).toHaveLength(3);
  });

  it('conserve les notifications reçues en direct quand l’historique est indisponible', () => {
    setup();
    live();
    source.push(RAW.created42);
    fixture.detectChanges();
    respond({ fail: 503 });
    expect(items()).toHaveLength(1);
    expect(q('[data-testid="history-error"]')!.textContent).toContain('restent affichées');
  });

  it('signale l’interruption du temps réel, sans perdre les données, puis le rétablissement', () => {
    setup();
    respond();
    expect(q('[data-testid="offline-banner"]')).not.toBeNull();
    expect(q('[data-testid="live-off"]')).not.toBeNull();
    expect(items()).toHaveLength(3);
    live();
    expect(q('[data-testid="offline-banner"]')).toBeNull();
    expect(q('[data-testid="live-on"]')).not.toBeNull();
  });

  it('actualise à la demande', () => {
    setup();
    respond();
    click('[data-testid="refresh"]');
    respond([RAW.created42]);
    expect(items()).toHaveLength(1);
  });

  /* ---------------- filtres ---------------- */

  it('filtre par recherche, signale l’absence de résultat et réinitialise', () => {
    setup();
    respond();
    type('[data-testid="search"]', 'affectation');
    expect(items()).toHaveLength(1);
    expect(q('[data-testid="result-count"]')!.textContent).toContain('1 résultat');
    type('[data-testid="search"]', 'zzz');
    expect(q('[data-testid="state-empty"]')!.textContent).toContain('Aucun résultat');
    click('[data-testid="reset-filters"]');
    expect(items()).toHaveLength(3);
  });

  it('filtre par onglet lu / non lu', () => {
    setup();
    respond();
    click('[data-testid="toggle-read"]');
    click('[data-tab="read"]');
    expect(items()).toHaveLength(1);
    click('[data-tab="unread"]');
    expect(items()).toHaveLength(2);
    click('[data-tab="all"]');
    expect(items()).toHaveLength(3);
  });

  it('filtre par catégorie, criticité et zone, avec des pastilles supprimables', () => {
    setup();
    respond();
    choose('[data-testid="filter-severity"]', 1); // Critique
    expect(items()).toHaveLength(1);
    expect(all('[data-testid="chip"]')).toHaveLength(1);
    all('[data-testid="chip"] button')[0].click();
    fixture.detectChanges();
    expect(items()).toHaveLength(3);

    choose('[data-testid="filter-zone"]', 1); // première zone présente (Zone Nord)
    expect(items()).toHaveLength(1);
    expect(titles()[0]).toContain('Incident n° 39');

    click('[data-testid="reset-filters"]');
    choose('[data-testid="filter-category"]', 3); // Affectation
    expect(items()).toHaveLength(1);
    expect(titles()[0]).toContain('Incident n° 41');
  });

  it('filtre par période : seules les notifications datées sont retenues', () => {
    setup();
    live();
    respond();
    source.push(RAW.closed37);
    fixture.detectChanges();
    choose('[data-testid="filter-period"]', 1); // Aujourd'hui
    expect(items()).toHaveLength(1);
    expect(titles()[0]).toContain('Incident n° 37');
  });

  it('un clic sur un indicateur applique le filtre correspondant', () => {
    setup();
    respond();
    click('[data-kpi="critical"]');
    expect(items()).toHaveLength(1);
    click('[data-kpi="unread"]');
    expect(items()).toHaveLength(3);
    click('[data-kpi="total"]');
    expect(q('[data-testid="chip"]')).toBeNull();
  });

  it('inverse le tri chronologique', () => {
    setup();
    respond();
    click('[data-testid="toggle-order"]');
    expect(titles()[0]).toContain('Incident n° 42');
  });

  it('pagine les longues listes', () => {
    setup();
    const many = Array.from({ length: 45 }, (_, i) => `Message ${i}`);
    respond(many);
    expect(q('[data-testid="pagination-info"]')!.textContent).toContain('1–20 sur 45');
    expect(items()).toHaveLength(20);
    click('[data-testid="pagination-next"]');
    expect(q('[data-testid="pagination-info"]')!.textContent).toContain('21–40 sur 45');
  });

  /* ---------------- sélection et détail ---------------- */

  it('affiche le détail d’une notification : criticité, zone, incident, anomalie et actions', () => {
    setup();
    respond();
    expect(q('[data-testid="no-selection"]')).not.toBeNull();
    items().find((i) => i.textContent!.includes('Incident n° 42'))!.click();
    fixture.detectChanges();
    const detail = q('[data-testid="notification-detail"]')!;
    expect(detail.textContent).toContain('Critique');
    expect(q('[data-testid="detail-zone"]')!.textContent).toContain('Zone Est');
    expect(q('[data-testid="detail-incident-id"]')!.textContent).toContain('#42');
    expect(q('[data-testid="detail-anomaly-id"]')!.textContent).toContain('anom-42');
    expect(q('[data-testid="detail-date"]')!.textContent).toContain('Non fournie par le service');
    expect(q('[data-testid="action-incident"]')!.getAttribute('href')).toBe('/incidents/42');
    expect(q('[data-testid="action-anomaly"]')!.getAttribute('href')).toBe('/alerts');
  });

  it('une notification sans incident ni anomalie n’affiche aucune action sans route', () => {
    setup();
    respond([RAW.unknown]);
    items()[0].click();
    fixture.detectChanges();
    expect(q('[data-testid="action-incident"]')).toBeNull();
    expect(q('[data-testid="action-anomaly"]')).toBeNull();
    expect(q('[data-testid="severity-unknown"]')).not.toBeNull();
  });

  it('affiche l’historique des notifications du même incident et permet d’y naviguer', () => {
    setup();
    respond([RAW.created42, CLOSED42]);
    items().find((i) => i.textContent!.includes('Nouvel incident'))!.click();
    fixture.detectChanges();
    const related = all('[data-testid="related"] button');
    expect(related).toHaveLength(1);
    expect(related[0].textContent).toContain('Clôture');
    related[0].click();
    fixture.detectChanges();
    expect(q('#notification-title')!.textContent).toContain('Clôture');
  });

  it('ouvre directement la notification demandée (lien depuis la cloche)', () => {
    const key = mergeMessages([RAW.created42, RAW.assigned41], [])[1].key;
    setup(key);
    respond([RAW.created42, RAW.assigned41]);
    expect(q('#notification-title')!.textContent).toContain('Incident n° 41');
  });

  it('conserve la sélection lors d’une actualisation', () => {
    setup();
    respond();
    items()[0].click();
    fixture.detectChanges();
    const title = q('#notification-title')!.textContent;
    click('[data-testid="refresh"]');
    respond();
    expect(q('#notification-title')!.textContent).toBe(title);
  });

  it('se déplace au clavier avec les flèches', () => {
    setup();
    respond();
    items()[0].click();
    fixture.detectChanges();
    const first = q('#notification-title')!.textContent;
    q('[role="list"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(q('#notification-title')!.textContent).not.toBe(first);
    q('[role="list"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
    fixture.detectChanges();
    expect(q('#notification-title')!.textContent).toBe(first);
  });

  /* ---------------- lecture ---------------- */

  it('marque une notification comme lue puis non lue, depuis la liste et depuis le détail', () => {
    setup();
    respond();
    expect(all('[data-testid="unread-dot"]')).toHaveLength(3);
    click('[data-testid="toggle-read"]');
    expect(kpi('unread')).toBe('2');
    expect(kpi('read')).toBe('1');
    expect(all('[data-testid="unread-dot"]')).toHaveLength(2);

    items()[0].click();
    fixture.detectChanges();
    click('[data-testid="detail-toggle-read"]');
    expect(Number(kpi('unread')) + Number(kpi('read'))).toBe(3);
  });

  it('tout marquer comme lu', () => {
    setup();
    respond();
    click('[data-testid="mark-all"]');
    expect(kpi('unread')).toBe('0');
    expect(kpi('read')).toBe('3');
    expect(q<HTMLButtonElement>('[data-testid="mark-all"]')!.disabled).toBe(true);
  });

  it('conserve l’état de lecture d’une visite à l’autre', () => {
    setup();
    respond();
    click('[data-testid="mark-all"]');
    fixture.destroy();
    TestBed.resetTestingModule();
    source = new FakeSource();
    setup();
    respond();
    expect(kpi('unread')).toBe('0');
  });
});
