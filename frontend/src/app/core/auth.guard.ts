import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';
import { PAGE_ROLES, PageKey } from './permissions';

/** Page réservée aux utilisateurs connectés. Sinon : retour à /login. */
export const authGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.isLoggedIn() ? true : router.createUrlTree(['/login']);
};

/** Page réservée à certains rôles. Non connecté : /login. Mauvais rôle : /forbidden. */
export const roleGuard = (...roles: string[]): CanActivateFn => () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.isLoggedIn()) {
    return router.createUrlTree(['/login']);
  }
  return auth.hasAnyRole(roles) ? true : router.createUrlTree(['/forbidden']);
};

/** Guard d'une page selon PAGE_ROLES : même règle que le menu, pour que menu et accès direct restent alignés. */
export const pageGuard = (page: PageKey): CanActivateFn => {
  const roles = PAGE_ROLES[page];
  return roles === null ? authGuard : roleGuard(...roles);
};
