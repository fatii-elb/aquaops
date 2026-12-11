import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { MessageComposer } from './message-composer';

describe('MessageComposer', () => {
  it('charge les contacts actifs, transmet le contexte et confirme le résultat du serveur', () => {
    TestBed.configureTestingModule({imports: [MessageComposer], providers: [provideHttpClient(), provideHttpClientTesting(),
      {provide: ActivatedRoute, useValue: {snapshot: {queryParamMap: convertToParamMap({informIncident: '42'})}}}]});
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(MessageComposer);
    const el: HTMLElement = fixture.nativeElement;
    fixture.detectChanges();
    http.expectOne('/api/assets/users/contacts').flush([{id:'sub-sup', username:'superviseur1', firstName:'Test', lastName:'Superviseur', roles:['superviseur']}]);
    fixture.detectChanges();
    const select = el.querySelector<HTMLSelectElement>('#message-target')!;
    select.value = 'user:sub-sup'; select.dispatchEvent(new Event('change'));
    const body = el.querySelector<HTMLTextAreaElement>('#message-body')!;
    body.value = 'La pression baisse'; body.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-testid="send-message"]')!.click();
    const req = http.expectOne('/api/notifications/messages');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({recipientId:'sub-sup', recipientRole:null, title:'Information concernant l’incident #42', message:'La pression baisse', severity:'LOW', incidentId:42});
    req.flush({sent:1}); fixture.detectChanges();
    expect(el.textContent).toContain('Message envoyé à 1 destinataire(s).');
    http.verify();
  });
});
