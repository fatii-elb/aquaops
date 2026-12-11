import { Component, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { homePath } from '../../core/permissions';

const ATTEMPT_KEY = 'aquaops.login.redirect.pending';

@Component({ selector: 'app-login', templateUrl: './login.html', host: { class: 'block' } })
export class Login {
  private auth = inject(AuthService);
  private router = inject(Router);
  readonly redirecting = signal(false);
  readonly ready = this.auth.readyForLogin;

  constructor() {
    if (this.auth.isLoggedIn()) {
      sessionStorage.removeItem(ATTEMPT_KEY);
      void this.router.navigateByUrl(homePath(roles => this.auth.hasAnyRole(roles)), { replaceUrl: true });
    } else if (this.ready && !sessionStorage.getItem(ATTEMPT_KEY)) {
      // One automatic attempt per navigation flow. An interrupted callback exposes retry,
      // rather than redirecting indefinitely. Credentials are entered only at Keycloak.
      this.submit();
    }
  }
  submit(): void {
    if (this.redirecting()) return;
    if (!this.ready) { window.location.reload(); return; }
    sessionStorage.setItem(ATTEMPT_KEY, '1');
    this.redirecting.set(true);
    try { this.auth.login(); }
    catch { this.redirecting.set(false); }
  }
}
