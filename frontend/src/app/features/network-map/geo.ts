export interface GeoPoint { lat: number; lon: number; }
export interface Pixel { x: number; y: number; }
export const TILE = 256;
export const MAX_LAT = 85.05112878;
export const W = 960, H = 560;
export function validPoint(lat: unknown, lon: unknown): boolean {
  return typeof lat === 'number' && typeof lon === 'number' && Number.isFinite(lat) && Number.isFinite(lon)
    && Math.abs(lat) <= MAX_LAT && Math.abs(lon) <= 180;
}
export function project(p: GeoPoint, zoom: number): Pixel {
  const size = TILE * 2 ** zoom;
  const rad = Math.max(-MAX_LAT, Math.min(MAX_LAT, p.lat)) * Math.PI / 180;
  return {x: (p.lon + 180) / 360 * size, y: (1 - Math.asinh(Math.tan(rad)) / Math.PI) / 2 * size};
}
export function unproject(p: Pixel, zoom: number): GeoPoint {
  const size = TILE * 2 ** zoom;
  return {lon: Math.max(-180, Math.min(180, p.x / size * 360 - 180)), lat: Math.max(-MAX_LAT, Math.min(MAX_LAT, Math.atan(Math.sinh(Math.PI * (1 - 2 * p.y / size))) * 180 / Math.PI))};
}
export function tiles(center: GeoPoint, z: number) {
  const c = project(center, z), left = c.x - W/2, top = c.y - H/2, count = 2 ** z;
  const result: {key: string; x: number; y: number; url: string}[] = [];
  for (let y = Math.floor(top/TILE); y <= Math.floor((top+H)/TILE); y++) {
    if (y < 0 || y >= count) continue;
    for (let x = Math.floor(left/TILE); x <= Math.floor((left+W)/TILE); x++) {
      if (x < 0 || x >= count) continue;
      result.push({key:`${z}/${x}/${y}`, x:x*TILE-left, y:y*TILE-top, url:`https://tile.openstreetmap.org/${z}/${x}/${y}.png`});
    }
  }
  return result;
}
export function fit(points: GeoPoint[]): { center: GeoPoint; zoom: number } {
  if (!points.length) return {center:{lat:0,lon:0},zoom:2};
  if (points.length === 1) return {center:points[0],zoom:13};
  for (let z = 16; z >= 2; z--) {
    const px = points.map(p=>project(p,z));
    const x0=Math.min(...px.map(p=>p.x)), x1=Math.max(...px.map(p=>p.x));
    const y0=Math.min(...px.map(p=>p.y)), y1=Math.max(...px.map(p=>p.y));
    if (z===2 || (x1-x0<W-140 && y1-y0<H-120)) return {center:unproject({x:(x0+x1)/2,y:(y0+y1)/2},z),zoom:z};
  }
  return {center:points[0],zoom:2};
}
