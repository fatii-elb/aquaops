import { describe, expect, it } from 'vitest';
import { loadReadKeys, saveReadKeys } from './notification-read-state';

class FakeStorage implements Storage {
  private data = new Map<string, string>();
  get length(): number { return this.data.size; }
  clear(): void { this.data.clear(); }
  getItem(key: string): string | null { return this.data.get(key) ?? null; }
  key(i: number): string | null { return [...this.data.keys()][i] ?? null; }
  removeItem(key: string): void { this.data.delete(key); }
  setItem(key: string, value: string): void { this.data.set(key, value); }
}

describe('état de lecture local', () => {
  it('enregistre et relit les clés lues, par utilisateur', () => {
    const storage = new FakeStorage();
    saveReadKeys('alice', new Set(['a#1', 'b#1']), storage);
    saveReadKeys('bob', new Set(['c#1']), storage);
    expect([...loadReadKeys('alice', storage)]).toEqual(['a#1', 'b#1']);
    expect([...loadReadKeys('bob', storage)]).toEqual(['c#1']);
    expect(loadReadKeys('carole', storage).size).toBe(0);
  });

  it('un contenu illisible ou inattendu donne un état vide', () => {
    const storage = new FakeStorage();
    storage.setItem('aquaops.notifications.read.u', '{pas du json');
    expect(loadReadKeys('u', storage).size).toBe(0);
    storage.setItem('aquaops.notifications.read.u', '{"a":1}');
    expect(loadReadKeys('u', storage).size).toBe(0);
    storage.setItem('aquaops.notifications.read.u', '["ok", 3, null]');
    expect([...loadReadKeys('u', storage)]).toEqual(['ok']);
  });

  it('un stockage indisponible ou qui échoue ne plante pas', () => {
    expect(loadReadKeys('u', null).size).toBe(0);
    expect(() => saveReadKeys('u', new Set(['a']), null)).not.toThrow();
    const broken = { getItem: () => { throw new Error('refusé'); }, setItem: () => { throw new Error('quota'); } } as unknown as Storage;
    expect(loadReadKeys('u', broken).size).toBe(0);
    expect(() => saveReadKeys('u', new Set(['a']), broken)).not.toThrow();
  });

  it('plafonne le nombre de clés conservées en gardant les plus récentes', () => {
    const storage = new FakeStorage();
    const keys = new Set(Array.from({ length: 2100 }, (_, i) => `k${i}`));
    saveReadKeys('u', keys, storage);
    const back = [...loadReadKeys('u', storage)];
    expect(back).toHaveLength(2000);
    expect(back[0]).toBe('k100');
    expect(back[1999]).toBe('k2099');
  });
});
