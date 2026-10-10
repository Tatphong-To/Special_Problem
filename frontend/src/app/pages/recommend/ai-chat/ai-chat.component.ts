import { MenuImageComponent } from '../../../shared/menu-image/menu-image.component';
import { AfterViewChecked, Component, ElementRef, HostListener, OnDestroy, OnInit, ViewChild, computed, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { NavbarComponent } from '../../../shared/navbar/navbar.component';
import { UserAvatarComponent } from '../../../shared/user-avatar/user-avatar.component';
import { AuthService } from '../../../auth.service';
import { AiChatResponse, AiChatTurn, AiMealGroup, AiRecipe, AiRecommendService } from '../../../ai-recommend.service';

const DEFAULT_CHIPS = ['เมนูอาหารเย็น', 'ของทอด', 'อาหารเผ็ด', 'ขอ 3 เมนูคลีน'];
const COUNTER_FROM = 250;

interface ChatMessage {
  role: 'user' | 'assistant';
  text: string;
  loading?: boolean;
  recipes?: AiRecipe[];
  notices?: string[];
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
 * แนะนำเมนูด้วย AI แบบแชต (/recommend/ai) — login และ guest ใช้ได้.
 * แชตอยู่ในหน่วยความจำของหน้า (รีเฟรช = ว่าง) แต่ประวัติการแนะนำอยู่ใน DB (กันซ้ำยังทำงาน).
 * ทุกข้อความแสดงเป็น text ธรรมดา ({{ }} — ไม่ render HTML)
 */
@Component({
  selector: 'app-ai-chat',
  standalone: true,
  imports: [MenuImageComponent, NavbarComponent, UserAvatarComponent, FormsModule, NgTemplateOutlet],
  templateUrl: './ai-chat.component.html',
  styleUrls: ['./ai-chat.component.css', './ai-chat-messages.css', './ai-chat-meals.css']
})
export class AiChatComponent implements OnInit, OnDestroy, AfterViewChecked {

  private api = inject(AiRecommendService);
  private router = inject(Router);
  readonly auth = inject(AuthService);
  private subs = new Subscription();
  private scrollPending = false;

  @ViewChild('thread') thread?: ElementRef<HTMLElement>;
  @ViewChild('input') input?: ElementRef<HTMLTextAreaElement>;

  readonly user = computed(() => this.auth.currentUser());
  chips = DEFAULT_CHIPS;
  maxLength = 300;
  messages: ChatMessage[] = [];
  draft = '';
  busy = false;
  announcement = '';
  guestLikePrompt = false;

  ngOnInit(): void {
    this.subs.add(this.api.config().subscribe({
      next: c => { this.chips = c.chips?.length ? c.chips : DEFAULT_CHIPS; this.maxLength = c.maxLength || 300; },
      error: () => { /* ใช้ค่าเริ่มต้น */ }
    }));
  }

  ngOnDestroy(): void {
    this.subs.unsubscribe();
  }

  ngAfterViewChecked(): void {
    if (this.scrollPending && this.thread) {
      this.scrollPending = false;
      const el = this.thread.nativeElement;
      el.scrollTop = el.scrollHeight;
      window.scrollTo({ top: document.body.scrollHeight });
    }
  }

  get started(): boolean {
    return this.messages.length > 0;
  }

  get showCounter(): boolean {
    return this.draft.length >= COUNTER_FROM;
  }

  get canSend(): boolean {
    return !this.busy && this.draft.trim().length > 0 && this.draft.length <= this.maxLength;
  }

  // ---------- ส่งข้อความ ----------

  onKeydown(e: KeyboardEvent): void {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      this.send();
    }
  }

  sendChip(chip: string): void {
    if (this.busy) return;
    this.draft = chip;
    this.send();
  }

  send(): void {
    const text = this.draft.trim();
    if (!text || this.busy || text.length > this.maxLength) return;
    const history = this.history();
    this.messages.push({ role: 'user', text });
    this.draft = '';
    this.request(this.api.ask(text, history));
  }

  more(msg: ChatMessage): void {
    if (this.busy || !msg.token) return;
    this.request(this.api.more(msg.token, this.history()));
  }

  /**
   * "ขอเมนูอื่น" ของมื้อเดียว (คำขอหลายมื้อ): แทนที่เฉพาะการ์ดของมื้อนั้น — ส่งเมนูที่กำลังแสดงทุกมื้อไปด้วย (ไม่ซ้ำ)
   * ทำได้ทีละมื้อ; ไม่นับโควตา
   */
  moreMeal(msg: ChatMessage, g: AiMealGroup): void {
    if (this.busy || msg.groupBusy || !msg.token) return;
    const showing = (msg.groups ?? []).flatMap(x => x.recipes.map(r => r.id));
    msg.groupBusy = g.meal;
    this.announcement = `กำลังหาเมนู${g.label}อื่นให้`;
    this.subs.add(this.api.moreMeal(msg.token, g.meal, showing, this.history()).subscribe({
      next: r => {
        msg.groupBusy = undefined;
        const fresh = r.groups?.find(x => x.meal === g.meal);
        if (fresh) {
          g.recipes = fresh.recipes;
          g.notFound = fresh.notFound;
          msg.recipes = (msg.groups ?? []).flatMap(x => x.recipes);
        }
        this.announcement = fresh?.recipes.length
          ? `${g.label}: ${fresh.recipes.map(x => x.displayName).join(', ')}`
          : `ไม่พบเมนู${g.label}อื่นตามเงื่อนไขแล้ว`;
      },
      error: () => {
        msg.groupBusy = undefined;
        this.announcement = 'ขอเมนูอื่นไม่สำเร็จ กรุณาลองใหม่';
      }
    }));
  }

  private request(obs: ReturnType<AiRecommendService['ask']>): void {
    const loading: ChatMessage = { role: 'assistant', text: '', loading: true };
    this.messages.push(loading);
    this.busy = true;
    this.scrollPending = true;
    this.subs.add(obs.subscribe({
      next: r => this.replace(loading, this.fromResponse(r)),
      error: (err: HttpErrorResponse) => {
        if (err.status === 429) {
          this.replace(loading, { role: 'assistant', text: 'วันนี้ถามครบแล้ว กลับมาใหม่พรุ่งนี้นะ', limitHit: true });
        } else {
          const msg = err.status === 400 ? (err.error?.message || 'ส่งข้อความไม่สำเร็จ กรุณาลองใหม่')
            : 'ขอโทษนะ ระบบขัดข้องชั่วคราว ลองใหม่อีกครั้ง';
          this.replace(loading, { role: 'assistant', text: msg, error: true });
        }
      }
    }));
  }

  private fromResponse(r: AiChatResponse): ChatMessage {
    const groups = r.groups?.length ? r.groups : undefined;
    // "ไม่พบเมนูสำหรับมื้อ…" แสดงในการ์ดของมื้อนั้นแล้ว → ไม่ซ้ำในรายการแจ้งเตือน
    const notices = groups ? r.notices.filter(n => !groups.some(g => g.notFound && n.startsWith('ไม่พบเมนูสำหรับ' + g.label)))
                           : r.notices;
    return { role: 'assistant', text: r.reply, recipes: r.recipes, notices, groups,
             token: r.recipes.length ? r.conditionsToken : undefined, likeBusy: new Set() };
  }

  private replace(loading: ChatMessage, msg: ChatMessage): void {
    const i = this.messages.indexOf(loading);
    if (i >= 0) this.messages[i] = msg;
    this.busy = false;
    this.scrollPending = true;
    const names = msg.recipes?.map(x => x.displayName).join(', ');
    this.announcement = msg.text + (names ? ' เมนู: ' + names : '');
    setTimeout(() => this.input?.nativeElement.focus());
  }

  /** ข้อความก่อนหน้าไม่เกิน 6 ข้อความ (ไม่รวมสถานะโหลด/ข้อความ error) */
  private history(): AiChatTurn[] {
    return this.messages.filter(m => !m.loading && !m.error && !m.limitHit && m.text)
      .map(m => ({ role: m.role, text: m.text }))
      .slice(-6);
  }

  // ---------- ถูกใจ ----------

  like(msg: ChatMessage, r: AiRecipe): void {
    if (r.liked || msg.likeBusy?.has(r.id)) return;
    if (!this.user()) {
      this.guestLikePrompt = true;
      setTimeout(() => document.querySelector<HTMLElement>('.mini-primary')?.focus());
      return;
    }
    msg.likeBusy?.add(r.id);
    this.subs.add(this.api.like(r.id).subscribe({
      next: () => { msg.likeBusy?.delete(r.id); r.liked = true; this.announcement = `ถูกใจ ${r.displayName} แล้ว`; },
      error: () => { msg.likeBusy?.delete(r.id); this.announcement = 'บันทึกเมนูที่ชอบไม่สำเร็จ กรุณาลองใหม่'; }
    }));
  }

  guestLogin(): void {
    this.guestLikePrompt = false;
    this.router.navigate(['/login'], { queryParams: { returnUrl: '/recommend/ai' } });
  }

  @HostListener('document:keydown.escape')
  closeGuestPrompt(): void {
    this.guestLikePrompt = false;
  }

  goLogin(): void {
    this.router.navigate(['/login'], { queryParams: { returnUrl: '/recommend/ai' } });
  }

  menuUrl(id: string): string {
    return '/menu/' + encodeURIComponent(id);
  }
}
