import { Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { NotificationToasts } from '../../features/notifications/notification-toasts';
import { AuthService } from '../auth.service';
import { PageKey, canAccessPage, showInMenu, homePath, roleLabel } from '../permissions';
import { NotificationStream } from '../notification-stream';
import { NotificationCenterStore } from '../../features/notifications-center/notification-center.store';

interface NavItem {
  key: string;
  page: PageKey;
  icon: string;
  label: string;
  link?: string;
}

/** Cadre commun des pages : menu à gauche, barre du haut (état du temps réel, cloche), contenu au centre. */
@Component({
  selector: 'app-shell',
  imports: [RouterLink, NotificationToasts],
  templateUrl: './app-shell.html',
})
export class AppShell {
  private auth = inject(AuthService);
  protected stream = inject(NotificationStream);
  /** État partagé des notifications : la cloche, la page Notifications et les compteurs lisent la même source. */
  protected center = inject(NotificationCenterStore);

  /** Dernier élément du fil d'Ariane. */
  readonly title = input('Supervision');
  /** Entrée du menu mise en évidence. */
  readonly active = input('incidents');
  /** Nombre d'anomalies ouvertes, affiché sur l'entrée « Alertes & Anomalies » (rien si nul ou absent). */
  readonly alertsCount = input<number | null>(null);

  protected readonly userName = this.auth.username || 'Utilisateur';
  protected readonly bellOpen = signal(false);

  /** Même menu et même ordre que le tableau de bord. Les droits viennent de PAGE_ROLES (les mêmes que les guards). */
  private readonly allNav: NavItem[] = [
    { key: 'dashboard', page: 'dashboard', icon: 'grid_view', label: 'Tableau de bord', link: '/dashboard' },
    { key: 'map', page: 'map', icon: 'map', label: 'Cartographie du réseau', link: '/map' },
    { key: 'assets', page: 'assets', icon: 'hub', label: 'Réseau & Actifs', link: '/assets' },
    { key: 'thresholds', page: 'thresholds', icon: 'tune', label: 'Seuils par zone', link: '/thresholds' },
    { key: 'rules', page: 'rules', icon: 'rule', label: 'Configuration de la détection', link: '/rules' },
    { key: 'telemetry', page: 'telemetry', icon: 'sensors', label: 'Télémétrie & Capteurs', link: '/telemetry' },
    { key: 'alerts', page: 'alerts', icon: 'warning', label: 'Alertes & Anomalies', link: '/alerts' },
    { key: 'notifications', page: 'notifications', icon: 'notifications', label: 'Notifications', link: '/notifications' },
    { key: 'incidents', page: 'incidents', icon: 'emergency', label: 'Centre de supervision', link: '/incidents' },
    { key: 'interventions', page: 'interventions', icon: 'engineering', label: 'Interventions', link: '/interventions' },
    { key: 'reports', page: 'reports', icon: 'analytics', label: 'Rapports & Analyses', link: '/reports' },
    { key: 'observability', page: 'observability', icon: 'monitor_heart', label: 'Observabilité', link: '/observability' },
    { key: 'admin', page: 'administration', icon: 'admin_panel_settings', label: 'Administration', link: '/administration' },
    { key: 'audit', page: 'audit', icon: 'history', label: "Journal d'audit", link: '/audit' },
  ];

  private readonly hasAnyRole = (roles: string[]) => this.auth.hasAnyRole(roles);

  /** Menu du rôle connecté : les pages non autorisées sont absentes (ni grisées, ni désactivées). */
  protected readonly nav: NavItem[] = this.allNav.filter((item) => showInMenu(item.page, this.hasAnyRole))
    .map(item => item.page === 'interventions' && homePath(this.hasAnyRole) === '/interventions'
      ? { ...item, label: 'Mes interventions' } : item)
    .sort((a, b) => homePath(this.hasAnyRole) === '/interventions'
      ? Number(b.page === 'interventions') - Number(a.page === 'interventions') : 0);

  /** Rôle affiché sous le nom de l'utilisateur. */
  protected readonly roleName = roleLabel(this.hasAnyRole);

  protected activeMenu(key: string): boolean {
    const active = this.active();
    return active === key || (key === 'rules' && active === 'thresholds') || (key === 'incidents' && active === 'alerts');
  }

  protected sectionTabs(): { key: PageKey; label: string; link: string }[] {
    const active = this.active();
    const tabs: { key: PageKey; label: string; link: string }[] =
      active === 'rules' || active === 'thresholds' ? [
        { key: 'rules', label: 'Règles de détection', link: '/rules' },
        { key: 'thresholds', label: 'Seuils par zone', link: '/thresholds' },
      ] : active === 'incidents' || active === 'alerts' ? [
        { key: 'incidents', label: 'Incidents', link: '/incidents' },
        { key: 'alerts', label: 'Anomalies', link: '/alerts' },
      ] : [];
    // Un technicien garde ses liens contextuels, pas une navigation vers les listes globales.
    if (homePath(this.hasAnyRole) === '/interventions') return [];
    return tabs.filter(t => canAccessPage(t.key, this.hasAnyRole));
  }

  protected badge(): string {
    const n = this.center.unreadCount();
    return n > 9 ? '9+' : String(n);
  }

  protected time(iso: string): string {
    return new Date(iso).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  }

  protected logout(): void {
    this.auth.logout();
  }
}
