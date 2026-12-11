import { Component, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';

interface UserAccount {
  id: string; username: string; firstName: string; lastName: string; email: string;
  enabled: boolean; roles: string[]; protectedAccount: boolean; otpRequired: boolean;
}
type UserMode = 'create'|'profile'|'role'|'password'|'enabled'|'mfa'|'logout';
interface UserPage { content: UserAccount[]; hasMore: boolean; }
const blank = () => ({username:'', firstName:'', lastName:'', email:'', role:'technicien', password:''});

@Component({ selector:'app-user-management', imports:[FormsModule], templateUrl:'./user-management.html' })
export class UserManagement {
  private http = inject(HttpClient);
  private base = '/api/assets/users';
  readonly roles = [{id:'technicien',label:'Technicien'},{id:'operateur',label:'Opérateur'},
    {id:'superviseur',label:'Superviseur'},{id:'administrateur',label:'Administrateur'}];
  readonly opened = signal(false);
  readonly users = signal<UserAccount[]>([]);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly success = signal('');
  readonly page = signal(0);
  readonly hasMore = signal(false);
  readonly mode = signal<UserMode|null>(null);
  readonly selected = signal<UserAccount|null>(null);
  form = blank();

  open(): void { this.opened.set(true); this.load(); }
  load(page = this.page()): void {
    if(this.busy()) return;
    this.busy.set(true); this.error.set(''); this.users.set([]); this.hasMore.set(false);
    this.http.get<UserPage>(this.base,{params:{page}}).subscribe({
      next: data => { this.users.set(data.content); this.page.set(page); this.hasMore.set(data.hasMore); this.busy.set(false); },
      error: err => { this.error.set(this.message(err)); this.busy.set(false); }
    });
  }
  begin(mode: UserMode, user: UserAccount|null = null): void {
    if(this.busy() || user?.protectedAccount) return;
    this.form = user ? {username:user.username,firstName:user.firstName,lastName:user.lastName,email:user.email,role:user.roles[0] || 'technicien',password:''} : blank();
    this.selected.set(user); this.mode.set(mode); this.error.set(''); this.success.set('');
  }
  cancel(): void { this.form = blank(); this.mode.set(null); this.selected.set(null); }
  submit(): void {
    const mode=this.mode(), u=this.selected(), f=this.form;
    if(!mode || this.busy() || (mode!=='create' && (!u || u.protectedAccount))) return;
    const url=`${this.base}/${encodeURIComponent(u?.id || '')}`;
    let request: Observable<unknown>;
    switch(mode) {
      case 'create': request=this.http.post(this.base,{...f}); break;
      case 'profile': request=this.http.put(`${url}/profile`,{firstName:f.firstName,lastName:f.lastName,email:f.email}); break;
      case 'role': request=this.http.put(`${url}/role`,{role:f.role}); break;
      case 'password': request=this.http.put(`${url}/password`,{password:f.password}); break;
      case 'enabled': request=this.http.put(`${url}/enabled`,{enabled:!u!.enabled}); break;
      case 'mfa': request=this.http.post(`${url}/mfa`,{}); break;
      case 'logout': request=this.http.post(`${url}/logout`,{}); break;
    }
    this.busy.set(true); this.error.set(''); this.success.set('');
    request.subscribe({next:()=>{this.busy.set(false); this.cancel(); this.success.set('Modification enregistrée dans Keycloak.'); this.load();},
      error:err=>{this.busy.set(false); this.form.password=''; this.error.set(this.message(err)+' Vérifiez l’état du compte avant de réessayer.');}});
  }
  label(role:string):string {return this.roles.find(r=>r.id===role)?.label || role;}
  private message(err:{status?:number}):string {
    switch(err.status){case 400:return 'Données refusées : vérifiez les champs et la politique de mot de passe.';
      case 401:return 'Session expirée. Reconnectez-vous.'; case 403:return 'Accès refusé ou compte protégé.';
      case 409:return 'Ce compte ou cette adresse existe déjà.'; case 503:return 'Le compte de service Keycloak doit être configuré.';
      default:return 'Impossible de communiquer avec le service de gestion des comptes.';}
  }
}
