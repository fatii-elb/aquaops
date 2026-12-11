import {describe,it,expect} from 'vitest';
import {fit,project,unproject,validPoint,tiles} from './geo';
describe('Cartographie WGS84',()=>{
  it('préserve les coordonnées après projection',()=>{
    const point={lat:31.63,lon:-8.01}; const result=unproject(project(point,12),12);
    expect(result.lat).toBeCloseTo(point.lat,8); expect(result.lon).toBeCloseTo(point.lon,8);
  });
  it('refuse les coordonnées manquantes et invalides mais accepte zéro',()=>{
    expect(validPoint(null,0)).toBe(false); expect(validPoint(0,0)).toBe(true);
    expect(validPoint(91,0)).toBe(false); expect(validPoint(0,181)).toBe(false);
  });
  it('cadre les deux points et limite les requêtes aux tuiles visibles',()=>{
    const p=[{lat:31.63,lon:-8.01},{lat:31.65,lon:-8.04}]; const view=fit(p);
    expect(view.zoom).toBeGreaterThan(8); expect(tiles(view.center,view.zoom).length).toBeLessThan(25);
  });
});
