import { Component, DestroyRef, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

interface Contact { id: string; username: string; firstName: string; lastName: string; roles: string[]; }
interface Sent { id: number; recipient: string; title: string; message: string; incidentId: number | null; at: string; }

@Component({
  selector: 'app-message-composer',
  template: `
    <section class="rounded-xl bg-surface-container-lowest p-space-lg shadow-sm flex flex-col gap-space-md">
      <div class="flex flex-wrap gap-space-sm">
        <button type="button" data-testid="compose-message" class="rounded-lg bg-primary px-space-md py-space-sm text-on-primary" (click)="open()">Informer / Nouvelle notification</button>
        <button type="button" class="rounded-lg bg-surface-container-high px-space-md py-space-sm" (click)="loadSent(0)">Messages envoyés</button>
      </div>
      @if (notice()) { <p role="status">{{ notice() }}</p> }
      @if (error()) { <p role="alert" class="text-error">{{ error() }}</p> }
      @if (editing()) {
        @if (incidentId()) { <p>Incident lié : #{{ incidentId() }}</p> }
        <label for="message-target">Destinataire</label>
        <select id="message-target" #target [value]="selected()" (change)="selected.set(target.value)" [disabled]="loading() || busy()" class="rounded-lg border p-space-sm">
          <option value="">Sélectionner un destinataire</option>
          @for (c of contacts(); track c.id) { <option [value]="'user:' + c.id">{{ c.firstName }} {{ c.lastName }} ({{ c.username }}) — {{ c.roles.join(', ') }}</option> }
          @for (r of roles; track r.key) { <option [value]="'role:' + r.key">{{ r.label }}</option> }
        </select>
        @if (loading()) { <p role="status">Chargement de l’annuaire…</p> }
        @if (incidentId()) { <p class="text-sm">Pour un incident, seuls les collaborateurs habilités et le technicien affecté peuvent recevoir le message.</p> }
        <label for="message-title">Objet</label>
        <input id="message-title" #subject maxlength="200" [value]="title()" (input)="title.set(subject.value)" [disabled]="busy()" class="rounded-lg border p-space-sm" />
        <label for="message-priority">Priorité</label>
        <select id="message-priority" #priority [value]="severity()" (change)="severity.set(priority.value)" [disabled]="busy()" class="rounded-lg border p-space-sm">
          <option value="LOW">Normale</option><option value="MEDIUM">Importante</option><option value="HIGH">Urgente</option><option value="CRITICAL">Critique</option>
        </select>
        <label for="message-body">Message</label>
        <textarea id="message-body" #body maxlength="1000" rows="4" [value]="message()" (input)="message.set(body.value)" [disabled]="busy()" class="rounded-lg border p-space-sm"></textarea>
        <div class="flex gap-space-sm">
          <button type="button" data-testid="send-message" [disabled]="busy() || loading() || !directoryReady() || !selected() || !title().trim() || !message().trim()" (click)="send()" class="rounded-lg bg-primary px-space-md py-space-sm text-on-primary disabled:opacity-50">Envoyer</button>
          <button type="button" [disabled]="busy()" (click)="editing.set(false)" class="rounded-lg border px-space-md py-space-sm">Annuler</button>
        </div>
      }
      @if (showSent()) {
        <h3 class="font-bold">Historique de mes messages envoyés</h3>
        @if (sentLoading()) { <p role="status">Chargement…</p> }
        @else if (!sentItems().length) { <p>Aucun message envoyé.</p> }
        @for (item of sentItems(); track item.id) {
          <article class="rounded-lg bg-surface-container-low p-space-md"><strong>{{ item.title }}</strong><p>À {{ item.recipient }} · {{ item.at }}</p>@if (item.incidentId) { <p>Incident #{{ item.incidentId }}</p> }<p class="whitespace-pre-wrap">{{ item.message }}</p></article>
        }
        <div class="flex gap-space-sm"><button type="button" [disabled]="sentLoading() || page() === 0" (click)="loadSent(page()-1)">Précédent</button><button type="button" [disabled]="sentLoading() || !hasMore()" (click)="loadSent(page()+1)">Suivant</button><button type="button" (click)="showSent.set(false)">Fermer</button></div>
      }
    </section>
  `,
})
export class MessageComposer {
  private http = inject(HttpClient);
  private destroyRef = inject(DestroyRef);
  private route = inject(ActivatedRoute);
  protected roles = [{key:'administrateur',label:'Tous les administrateurs'}, {key:'superviseur',label:'Tous les superviseurs'}, {key:'operateur',label:'Tous les opérateurs'}, {key:'technicien',label:'Tous les techniciens'}];
  protected contacts = signal<Contact[]>([]);
  protected editing = signal(false);
  protected loading = signal(false);
  protected directoryReady = signal(false);
  protected busy = signal(false);
  protected selected = signal('');
  protected title = signal('');
  protected message = signal('');
  protected severity = signal('LOW');
  protected incidentId = signal<number | null>(null);
  protected notice = signal('');
  protected error = signal('');
  protected showSent = signal(false);
  protected sentLoading = signal(false);
  protected sentItems = signal<Sent[]>([]);
  protected page = signal(0);
  protected hasMore = signal(false);

  constructor() {
    // Tests de la page peuvent fournir un ActivatedRoute minimal.
    const raw = this.route.snapshot?.queryParamMap?.get('informIncident');
    const id = Number(raw);
    if (raw && Number.isSafeInteger(id) && id > 0 && id <= 2147483647) {
      this.incidentId.set(id); this.title.set('Information concernant l’incident #' + id); this.open();
    }
  }
  protected open(): void {
    if (this.busy() || this.loading()) return;
    this.editing.set(true); this.error.set(''); this.notice.set(''); this.loading.set(true); this.directoryReady.set(false); this.contacts.set([]);
    this.http.get<Contact[]>('/api/assets/users/contacts').pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: contacts => { this.contacts.set(contacts); this.loading.set(false); this.directoryReady.set(true); },
      error: () => { this.loading.set(false); this.error.set('Annuaire indisponible. Cliquez sur Informer pour réessayer.'); },
    });
  }
  protected send(): void {
    if (this.busy() || !this.directoryReady() || !this.selected() || !this.title().trim() || !this.message().trim()) return;
    const value = this.selected();
    this.busy.set(true); this.error.set(''); this.notice.set('');
    this.http.post<{sent:number}>('/api/notifications/messages', {
      recipientId: value.startsWith('user:') ? value.slice(5) : null,
      recipientRole: value.startsWith('role:') ? value.slice(5) : null,
      title: this.title().trim(), message: this.message().trim(), severity: this.severity(), incidentId: this.incidentId(),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: result => { this.busy.set(false); this.editing.set(false); this.notice.set('Message envoyé à ' + result.sent + ' destinataire(s).'); this.message.set(''); this.title.set(''); this.selected.set(''); this.incidentId.set(null); if (this.showSent()) this.loadSent(0); },
      error: () => { this.busy.set(false); this.error.set('Envoi non confirmé. Vérifiez le destinataire et les messages envoyés avant de réessayer.'); },
    });
  }
  protected loadSent(page: number): void {
    if (this.sentLoading()) return;
    this.showSent.set(true); this.sentLoading.set(true); this.error.set(''); this.sentItems.set([]); this.hasMore.set(false);
    const params: Record<string,string> = { page: String(page) };
    if (this.incidentId()) params['incidentId'] = String(this.incidentId());
    this.http.get<{content:Sent[];hasMore:boolean}>('/api/notifications/messages/sent', {params}).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: result => { this.sentItems.set(result.content); this.hasMore.set(result.hasMore); this.page.set(page); this.sentLoading.set(false); },
      error: () => { this.sentLoading.set(false); this.error.set('Historique indisponible.'); },
    });
  }
}
