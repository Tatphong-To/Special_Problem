import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';

export interface TastePreference {
  tastes: string[];       // เผ็ด, เปรี้ยว, หวาน, เค็ม, กลมกล่อม
  foodTypes: string[];    // จานเดี่ยว, ก๋วยเตี๋ยว, คลีน, ของทอด, ผัด, ต้ม/แกง
  budget: string | null;  // 'under50' | '50to100' | 'over100' | 'unlimited'
}

const STORAGE_KEY = 'kinrai_pending_preferences';

const EMPTY_PREFERENCE: TastePreference = {
  tastes: [],
  foodTypes: [],
  budget: null,
};

@Injectable({ providedIn: 'root' })
export class PreferenceService {

  preference = signal<TastePreference>(this.loadFromStorage());

  constructor(private http: HttpClient) {}

  private loadFromStorage(): TastePreference {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    return raw ? { ...EMPTY_PREFERENCE, ...JSON.parse(raw) } : { ...EMPTY_PREFERENCE };
  }

  private saveToStorage(pref: TastePreference): void {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(pref));
  }

  // ---------- Step 1: รสชาติ (multi-select) ----------
  toggleTaste(taste: string): void {
    const current = this.preference();
    const exists = current.tastes.includes(taste);
    const updated: TastePreference = {
      ...current,
      tastes: exists ? current.tastes.filter(t => t !== taste) : [...current.tastes, taste],
    };
    this.preference.set(updated);
    this.saveToStorage(updated);
  }

  isTasteSelected(taste: string): boolean {
    return this.preference().tastes.includes(taste);
  }

  // ---------- Step 2: ประเภทอาหาร (multi-select) ----------
  toggleFoodType(type: string): void {
    const current = this.preference();
    const exists = current.foodTypes.includes(type);
    const updated: TastePreference = {
      ...current,
      foodTypes: exists ? current.foodTypes.filter(t => t !== type) : [...current.foodTypes, type],
    };
    this.preference.set(updated);
    this.saveToStorage(updated);
  }

  isFoodTypeSelected(type: string): boolean {
    return this.preference().foodTypes.includes(type);
  }

  // ---------- Step 3: งบประมาณ (single-select) ----------
  setBudget(budget: string): void {
    const updated: TastePreference = { ...this.preference(), budget };
    this.preference.set(updated);
    this.saveToStorage(updated);
  }

  isBudgetSelected(budget: string): boolean {
    return this.preference().budget === budget;
  }

  // ---------- ตรวจสอบ / sync ----------
  hasPendingPreferences(): boolean {
    const p = this.preference();
    return p.tastes.length > 0 || p.foodTypes.length > 0 || p.budget !== null;
  }

  /**
   * เรียกทันทีหลัง login/signup สำเร็จเท่านั้น (มี JWT แล้ว)
   * ถ้าผู้ใช้ไม่เคย login เลย เมธอดนี้จะไม่ถูกเรียก
   * และค่าจะอยู่แค่ใน sessionStorage ของเครื่อง ไม่ขึ้น backend
   */
  syncToBackend(): void {
    const pending = this.loadFromStorage();
    if (!this.hasPendingPreferences()) return; // ไม่มีอะไรต้อง sync

    this.http.post('/api/preferences', pending).subscribe({
      next: () => {
        sessionStorage.removeItem(STORAGE_KEY); // sync สำเร็จ ลบของชั่วคราวทิ้ง
      },
      error: (err) => {
        console.error('Sync preference ไม่สำเร็จ จะลองใหม่ตอน login ครั้งหน้า', err);
        // ไม่ลบ sessionStorage ไว้ก่อน เผื่อ retry ได้
      }
    });
  }

  reset(): void {
    this.preference.set({ ...EMPTY_PREFERENCE });
    sessionStorage.removeItem(STORAGE_KEY);
  }
}