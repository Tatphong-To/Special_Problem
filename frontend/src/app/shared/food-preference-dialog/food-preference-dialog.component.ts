import {
  AfterViewInit, Component, ElementRef, EventEmitter, HostListener, Input, OnDestroy, OnInit, Output, ViewChild
} from '@angular/core';
import { FOOD_PREFERENCE_OPTIONS, FoodPreferenceKey, FoodPreferenceOption } from '../../food-preference.service';
import { FormsModule } from '@angular/forms';
import { AllergenOptions, AllergyService, AllergyValue } from '../../allergy.service';

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])';

/** emoji เล็ก ๆ ต่อตัวเลือกอาหารที่แพ้ (key จาก allergens.yml — key ใหม่ที่ไม่มีในนี้แสดง ⚠️) */
const ALLERGEN_EMOJI: Record<string, string> = {
  shrimp: '🦐', crab: '🦀', shellfish: '🦪', fish: '🐟', peanut: '🥜',
  soy: '🫘', milk: '🥛', egg: '🥚', wheat: '🌾', sesame: '🥯'
};

/** ผลของ pop-up ทั้ง 2 ขั้น */
export interface FoodPreferenceChoice {
  preferences: FoodPreferenceKey[];
  allergies: AllergyValue;
}

/**
 * Pop-up 2 ขั้น ตอนกด "เริ่มสุ่มเมนู" / "ปรับความชอบ":
 * 1) "บอกเราหน่อย คุณชอบอาหารแบบไหน" — เลือกได้หลายข้อ (กดซ้ำ = ยกเลิก), "ไปกันต่อ" (≥ 1) → ขั้นที่ 2
 * 2) "มีอาหารที่แพ้ไหม?" — ตัวเลือกมาตรฐานจาก GET /api/allergens + พิมพ์เพิ่มเอง (กฎเดียวกับหน้าโปรไฟล์) + "ไม่มีอาหารที่แพ้";
 *    ไม่บังคับเลือก. "ย้อนกลับ" → ขั้นที่ 1 (ค่าทั้งสองขั้นยังอยู่). "เริ่มสุ่มเมนู" → {@link confirmed}.
 * ไม่บันทึกเอง: หน้าที่เปิดเป็นคนบันทึก (login → PATCH /me + PUT ความชอบ, guest → หน่วยความจำ) แล้วคุม {@link busy} / {@link errorMessage}.
 * ปิดด้วย X / Esc / backdrop ขั้นไหนก็ได้ → {@link dismissed} (ไม่บันทึกทั้งสองขั้น).
 * a11y: role=dialog, aria-modal, focus trap, ย้าย focus ไปหัวข้อเมื่อเปลี่ยนขั้น, คืน focus ตอนปิด, ล็อก scroll หน้าหลัง.
 */
@Component({
  selector: 'app-food-preference-dialog',
  standalone: true,
  imports: [FormsModule],
  templateUrl: './food-preference-dialog.component.html',
  styleUrls: ['./food-preference-dialog.component.css', './food-preference-allergy.css']
})
export class FoodPreferenceDialogComponent implements OnInit, AfterViewInit, OnDestroy {

  /** ค่าที่ติ๊กไว้ก่อน ("ปรับความชอบ" ของผู้ใช้ login) — guest ส่ง null เสมอ */
  @Input() initial: FoodPreferenceKey[] | null = null;
  /** อาหารที่แพ้ที่ติ๊กไว้ก่อน (login = จากโปรไฟล์, guest = จากหน่วยความจำ) */
  @Input() initialAllergies: AllergyValue | null = null;
  @Input() busy = false;
  @Input() errorMessage = '';
  @Output() confirmed = new EventEmitter<FoodPreferenceChoice>();
  @Output() dismissed = new EventEmitter<void>();

  readonly options = FOOD_PREFERENCE_OPTIONS;
  step: 1 | 2 = 1;
  selected = new Set<FoodPreferenceKey>();
  /** รูปไอคอนที่โหลดไม่ได้ → แสดง emoji แทน */
  brokenIcons = new Set<FoodPreferenceKey>();
  bannerBroken = false;
  readonly collage = ['clean', 'stirfry', 'noodle', 'soup', 'fried', 'single'];

  // ---------- ขั้นที่ 2 ----------
  allergenOptions: AllergenOptions | null = null;
  allergenLoadError = false;
  allergyKeys = new Set<string>();
  allergyCustom: string[] = [];
  /** กด "ไม่มีอาหารที่แพ้" — หลุดเองเมื่อเลือก/เพิ่มอาหารอื่น */
  noAllergy = false;
  draft = '';
  draftError = '';

  @ViewChild('dialog') dialogRef!: ElementRef<HTMLElement>;

  private previousOverflow = '';
  private previousFocus: HTMLElement | null = null;
  private backdropPressed = false;

  constructor(private allergies: AllergyService) {}

  ngOnInit(): void {
    (this.initial ?? []).forEach(k => this.selected.add(k));
    (this.initialAllergies?.keys ?? []).forEach(k => this.allergyKeys.add(k));
    this.allergyCustom = [...(this.initialAllergies?.custom ?? [])];
    this.allergies.options().subscribe({
      next: o => (this.allergenOptions = o),
      error: () => (this.allergenLoadError = true)
    });
    this.previousFocus = document.activeElement as HTMLElement | null;
    this.previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
  }

  ngAfterViewInit(): void {
    setTimeout(() => this.dialogRef?.nativeElement.querySelector<HTMLElement>('.fpd-card')?.focus());
  }

  ngOnDestroy(): void {
    document.body.style.overflow = this.previousOverflow;
    const target = this.previousFocus;
    setTimeout(() => target?.isConnected && target.focus());
  }

  // ---------- ขั้นที่ 1 ----------

  toggle(key: FoodPreferenceKey): void {
    if (this.selected.has(key)) {
      this.selected.delete(key);
    } else {
      this.selected.add(key);
    }
  }

  isSelected(key: FoodPreferenceKey): boolean {
    return this.selected.has(key);
  }

  next(): void {
    if (this.busy || this.selected.size === 0) return;
    this.step = 2;
    this.focusTitle();
  }

  back(): void {
    if (this.busy) return;
    this.step = 1;
    this.draftError = '';
    this.focusTitle();
  }

  // ---------- ขั้นที่ 2 ----------

  get maxItems(): number { return this.allergenOptions?.customMaxItems ?? 10; }
  get maxLength(): number { return this.allergenOptions?.customMaxLength ?? 30; }

  emoji(key: string): string {
    return ALLERGEN_EMOJI[key] ?? '⚠️';
  }

  toggleAllergy(key: string): void {
    if (this.allergyKeys.has(key)) {
      this.allergyKeys.delete(key);
    } else {
      this.allergyKeys.add(key);
      this.noAllergy = false;
    }
  }

  chooseNone(): void {
    this.noAllergy = true;
    this.allergyKeys.clear();
    this.allergyCustom = [];
    this.draft = '';
    this.draftError = '';
  }

  addCustom(): void {
    const v = this.draft.trim().replace(/\s+/g, ' ');
    this.draftError = '';
    if (!v) return;
    if ([...v].length > this.maxLength) { this.draftError = `แต่ละรายการยาวไม่เกิน ${this.maxLength} ตัวอักษร`; return; }
    if (this.allergyCustom.includes(v)) { this.draft = ''; return; }
    if (this.allergyCustom.length >= this.maxItems) { this.draftError = `เพิ่มเองได้ไม่เกิน ${this.maxItems} รายการ`; return; }
    this.allergyCustom = [...this.allergyCustom, v];
    this.noAllergy = false;
    this.draft = '';
  }

  onDraftKeydown(e: KeyboardEvent): void {
    if (e.key === 'Enter') {
      e.preventDefault();
      this.addCustom();
    }
  }

  removeCustom(item: string): void {
    this.draftError = '';
    this.allergyCustom = this.allergyCustom.filter(c => c !== item);
  }

  submit(): void {
    if (this.busy || this.selected.size === 0) return;
    const order = this.allergenOptions?.items.map(i => i.key) ?? [];
    this.confirmed.emit({
      // เรียงตามลำดับการ์ด/ตัวเลือก (ค่าที่ส่ง backend คงที่ ไม่ขึ้นกับลำดับคลิก)
      preferences: this.options.map(o => o.key).filter(k => this.selected.has(k)),
      allergies: { keys: [...this.allergyKeys].sort((a, b) => order.indexOf(a) - order.indexOf(b)), custom: [...this.allergyCustom] }
    });
  }

  close(): void {
    if (!this.busy) this.dismissed.emit();
  }

  onIconError(option: FoodPreferenceOption): void {
    this.brokenIcons.add(option.key);
  }

  onBackdropMouseDown(event: MouseEvent): void {
    this.backdropPressed = event.target === event.currentTarget;
  }

  onBackdropClick(event: MouseEvent): void {
    if (this.backdropPressed && event.target === event.currentTarget) {
      this.close();
    }
    this.backdropPressed = false;
  }

  @HostListener('document:keydown', ['$event'])
  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      this.close();
    } else if (event.key === 'Tab') {
      this.trapTab(event);
    }
  }

  @HostListener('document:focusin', ['$event'])
  onFocusIn(event: FocusEvent): void {
    const dialog = this.dialogRef?.nativeElement;
    if (dialog && event.target instanceof Node && !dialog.contains(event.target)) {
      dialog.querySelector<HTMLElement>(FOCUSABLE)?.focus();
    }
  }

  /** เปลี่ยนขั้น → focus หัวข้อของขั้นใหม่ (screen reader อ่านขั้นใหม่, ไม่หลุดไป body) */
  private focusTitle(): void {
    setTimeout(() => this.dialogRef?.nativeElement.querySelector<HTMLElement>('#fpd-title')?.focus());
  }

  private trapTab(event: KeyboardEvent): void {
    const dialog = this.dialogRef?.nativeElement;
    if (!dialog) return;
    const items = Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE));
    if (!items.length) return;
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement as HTMLElement | null;
    const inside = !!active && dialog.contains(active);
    if (event.shiftKey && (active === first || !inside)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && (active === last || !inside)) {
      event.preventDefault();
      first.focus();
    }
  }
}
