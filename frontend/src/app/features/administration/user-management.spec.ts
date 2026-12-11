import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, it, expect, afterEach } from 'vitest';
import { UserManagement } from './user-management';

const base='/api/assets/users';
const account={id:'u1',username:'tech1',firstName:'Test',lastName:'User',email:'tech1@example.test',enabled:true,roles:['technicien'],protectedAccount:false,otpRequired:true};
function setup(){
  TestBed.configureTestingModule({providers:[provideHttpClient(),provideHttpClientTesting()]});
  return {component:TestBed.createComponent(UserManagement).componentInstance,http:TestBed.inject(HttpTestingController)};
}
afterEach(()=>TestBed.inject(HttpTestingController).verify());
describe('Gestion des utilisateurs',()=>{
  it('charge une page réelle de comptes',()=>{
    const {component:c,http}=setup(); c.open();
    http.expectOne(base+'?page=0').flush({content:[account],hasMore:false});
    expect(c.users()).toEqual([account]);
  });
  it('crée un compte puis actualise la liste et efface le mot de passe',()=>{
    const {component:c,http}=setup(); c.begin('create');
    c.form={username:'tech1',firstName:'Test',lastName:'User',email:'tech1@example.test',role:'technicien',password:'Temporary-123!'};
    c.submit(); const req=http.expectOne(base); expect(req.request.method).toBe('POST');
    expect(req.request.body.role).toBe('technicien'); req.flush(account);
    http.expectOne(base+'?page=0').flush({content:[account],hasMore:false});
    expect(c.form.password).toBe(''); expect(c.mode()).toBeNull();
  });
  it('interdit les modifications de comptes protégés dans l’interface',()=>{
    const {component:c,http}=setup(); c.begin('password',{...account,protectedAccount:true}); c.submit();
    expect(c.mode()).toBeNull(); http.expectNone(base+'/u1/password');
  });
  it('affiche une erreur explicite si le compte de service manque',()=>{
    const {component:c,http}=setup(); c.open();
    http.expectOne(base+'?page=0').flush({}, {status:503,statusText:'Unavailable'});
    expect(c.error()).toContain('compte de service');
  });
});
