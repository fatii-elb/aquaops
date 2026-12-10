import { Directive, TemplateRef, ViewContainerRef, effect, inject, input } from '@angular/core';
import { AuthService } from './auth.service';
import { PageKey, canAccessPage } from './permissions';

/**
 * Affiche l'élément seulement si l'utilisateur peut ouvrir la page donnée (voir permissions.ts).
 * Usage : <a *appCanAccess="'assets'" routerLink="/assets">…</a>. L'élément est retiré du DOM, pas grisé.
 */
@Directive({ selector: '[appCanAccess]' })
export class CanAccessDirective {
  private auth = inject(AuthService);
  private template = inject(TemplateRef<unknown>);
  private container = inject(ViewContainerRef);

  readonly appCanAccess = input.required<PageKey>();

  constructor() {
    effect(() => {
      this.container.clear();
      if (canAccessPage(this.appCanAccess(), (roles) => this.auth.hasAnyRole(roles))) {
        this.container.createEmbeddedView(this.template);
      }
    });
  }
}
