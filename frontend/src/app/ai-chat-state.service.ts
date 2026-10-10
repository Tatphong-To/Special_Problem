import { Injectable, effect, inject } from '@angular/core';
import { AuthService } from './auth.service';
import { AiMealGroup, AiRecipe } from './ai-recommend.service';

export interface ChatMessage {
  role: 'user' | 'assistant';
  text: string;
  loading?: boolean;
  recipes?: AiRecipe[];
  notices?: string[];
  /** conditionsToken — "ขอเมนูอื่น" ใช้เงื่อนไขเดิม */
  token?: string;
  limitHit?: boolean;
  error?: boolean;
  likeBusy?: Set<string>;
  /** คำขอหลายมื้อ → การ์ดแยกตามมื้อ */
  groups?: AiMealGroup[];
  /** มื้อที่กำลัง "ขอเมนูอื่น" (ทีละมื้อ) */
  groupBusy?: string;
}

/**
 * แชต AI ของหน้า /recommend/ai ที่ต้องอยู่รอดเมื่อไปหน้ารายละเอียดเมนูแล้วกดย้อนกลับ: ข้อความ (รวม conditionsToken และสถานะถูกใจ
 * ในการ์ด), ข้อความที่พิมพ์ค้าง และตำแหน่ง scroll. เก็บในหน่วยความจำของ service เท่านั้น (ไม่ใช้ localStorage/sessionStorage) →
 * รีเฟรช = ว่าง. ผู้ใช้เปลี่ยน (logout, login, สลับบัญชี) → ล้างทันที กันแชตของ guest/บัญชีก่อนหน้าค้าง
 */
@Injectable({ providedIn: 'root' })
export class AiChatStateService {

  private auth = inject(AuthService);
  /** เจ้าของแชต: id ผู้ใช้ หรือ null = guest */
  private owner: string | null = this.auth.currentUser()?.id ?? null;

  messages: ChatMessage[] = [];
  draft = '';
  scrollY = 0;

  constructor() {
    effect(() => {
      const id = this.auth.currentUser()?.id ?? null;
      if (id !== this.owner) {
        this.owner = id;
        this.clear();
      }
    });
  }

  clear(): void {
    this.messages = [];
    this.draft = '';
    this.scrollY = 0;
  }
}
