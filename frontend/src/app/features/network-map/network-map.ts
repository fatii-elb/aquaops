import {Component, DestroyRef, OnInit, computed, inject, signal} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {FormsModule} from '@angular/forms';
import {takeUntilDestroyed} from '@angular/core/rxjs-interop';
import {timer, switchMap, catchError, of} from 'rxjs';
import {AppShell} from '../../core/layout/app-shell';
import {AuthService} from '../../core/auth.service';
import {AssetsApi} from '../assets/assets-api';
import {Zone, EMPTY_SNAPSHOT} from '../assets/assets.model';
import {DashboardApi} from '../dashboard/data/dashboard-api';
import {ZoneStatus} from '../dashboard/data/dashboard.model';
import {GeoPoint, Pixel, fit, project, unproject, validPoint, tiles, W, H} from './geo';

@Component({selector:'app-network-map',imports:[AppShell,FormsModule],templateUrl:'./network-map.html',styleUrl:'./network-map.css'})
export class NetworkMap implements OnInit {
  private assets=inject(AssetsApi); private dashboard=inject(DashboardApi); private http=inject(HttpClient);
  private auth=inject(AuthService); private destroy=inject(DestroyRef);
  readonly admin=this.auth.hasAnyRole(['administrateur']);
  readonly canReadStatus=this.auth.hasAnyRole(['administrateur','superviseur','operateur']);
  readonly snapshot=signal(EMPTY_SNAPSHOT); readonly statuses=signal<ZoneStatus[]>([]);
  readonly loading=signal(true); readonly error=signal(''); readonly statusError=signal(false);
  readonly center=signal<GeoPoint>({lat:0,lon:0}); readonly zoom=signal(2);
  readonly selected=signal<number|null>(null); readonly search=signal('');
  readonly baseMap=signal(true); readonly tileFailed=signal(false); readonly expanded=signal(false);
  readonly saving=signal(false); readonly saveError=signal(''); readonly pickMode=signal(false);
  lat:number|null=null; lon:number|null=null;
  private drag:{pointer:number; start:Pixel; center:Pixel; moved:boolean}|null=null;
  readonly allLocated=computed(()=>this.snapshot().zones.filter(z=>validPoint(z.latitude,z.longitude)));
  readonly zones=computed(()=>this.snapshot().zones.filter(z=>z.name.toLowerCase().includes(this.search().trim().toLowerCase())));
  readonly selectedZone=computed(()=>this.snapshot().zones.find(z=>z.id===this.selected())??null);
  readonly tileList=computed(()=>this.baseMap()?tiles(this.center(),this.zoom()):[]);
  readonly markers=computed(()=>{
    const c=project(this.center(),this.zoom());
    return this.zones().filter(z=>validPoint(z.latitude,z.longitude)).map(z=>{
      const p=project({lat:z.latitude!,lon:z.longitude!},this.zoom());
      return {zone:z,x:p.x-c.x+W/2,y:p.y-c.y+H/2};
    });
  });
  ngOnInit(){
    this.refresh(true);
    if(this.canReadStatus) timer(0,15000).pipe(switchMap(()=>this.dashboard.overview({zoneId:null,type:null,severity:null,period:'24h'}).pipe(catchError(()=>of(null)))),takeUntilDestroyed(this.destroy)).subscribe(data=>{
      this.statuses.set(data?.zones??[]); this.statusError.set(!data);
    });
  }
  refresh(reframe=false){
    this.loading.set(true); this.error.set('');
    this.assets.loadAll().pipe(takeUntilDestroyed(this.destroy)).subscribe({next:data=>{
      this.snapshot.set(data); this.loading.set(false); if(reframe)this.fitAll();
    },error:()=>{this.error.set('Inventaire indisponible. Réessayez.');this.loading.set(false);}});
  }
  fitAll(){const v=fit(this.allLocated().map(z=>({lat:z.latitude!,lon:z.longitude!})));this.center.set(v.center);this.zoom.set(v.zoom);this.tileFailed.set(false);}
  setZoom(d:number){this.zoom.update(z=>Math.min(18,Math.max(2,z+d)));this.tileFailed.set(false);}
  pan(dx:number,dy:number){const p=project(this.center(),this.zoom());this.center.set(unproject({x:p.x+dx,y:p.y+dy},this.zoom()));}
  state(id:number){return this.statuses().find(z=>z.id===id)?.state??'INCONNU';}
  color(id:number){return ({NORMAL:'#16a34a',ALERTE:'#d97706',CRITIQUE:'#dc2626',INCONNU:'#64748b'} as const)[this.state(id)];}
  select(z:Zone, focus=false){this.selected.set(z.id);this.lat=z.latitude??null;this.lon=z.longitude??null;this.saveError.set('');this.pickMode.set(false);if(focus&&validPoint(z.latitude,z.longitude)){this.center.set({lat:z.latitude!,lon:z.longitude!});this.zoom.set(Math.max(12,this.zoom()));}}
  count(id:number, key:'sensors'|'pumps'|'tanks'|'pipes'){return this.snapshot()[key].filter(a=>a.zoneId===id).length;}
  private local(e:PointerEvent):Pixel {const r=(e.currentTarget as SVGSVGElement).getBoundingClientRect();return {x:(e.clientX-r.left)*W/r.width,y:(e.clientY-r.top)*H/r.height};}
  pointerDown(e:PointerEvent){if(e.button!==0)return;this.drag={pointer:e.pointerId,start:this.local(e),center:project(this.center(),this.zoom()),moved:false};(e.currentTarget as SVGSVGElement).setPointerCapture(e.pointerId);}
  pointerMove(e:PointerEvent){const d=this.drag;if(!d||d.pointer!==e.pointerId)return;const p=this.local(e),dx=p.x-d.start.x,dy=p.y-d.start.y;if(Math.hypot(dx,dy)>5)d.moved=true;if(d.moved)this.center.set(unproject({x:d.center.x-dx,y:d.center.y-dy},this.zoom()));}
  pointerUp(e:PointerEvent){const d=this.drag;this.drag=null;if(!d||d.pointer!==e.pointerId||d.moved||!this.pickMode()||!this.admin||!this.selectedZone())return;const p=this.local(e),c=project(this.center(),this.zoom());const v=unproject({x:c.x+p.x-W/2,y:c.y+p.y-H/2},this.zoom());this.lat=Number(v.lat.toFixed(6));this.lon=Number(v.lon.toFixed(6));this.pickMode.set(false);}
  cancelDrag(){this.drag=null;}
  save(clear=false){const zone=this.selectedZone();if(!this.admin||!zone||this.saving())return;
    if(!clear&&!validPoint(this.lat,this.lon)){this.saveError.set('Saisissez une latitude et une longitude valides.');return;}
    this.saving.set(true);this.saveError.set('');
    this.http.put<Zone>(`/api/assets/zones/${zone.id}/location`,{latitude:clear?null:this.lat,longitude:clear?null:this.lon}).pipe(takeUntilDestroyed(this.destroy)).subscribe({next:z=>{this.snapshot.update(s=>({...s,zones:s.zones.map(x=>x.id===z.id?z:x)}));if(this.selected()===z.id)this.select(z,true);this.saving.set(false);},error:()=>{this.saveError.set('Enregistrement refusé ou indisponible.');this.saving.set(false);}});
  }
}
