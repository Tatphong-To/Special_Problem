import {
  AfterViewInit, Component, ElementRef, EventEmitter, HostListener, Input, OnDestroy, OnInit, Output, ViewChild
} from '@angular/core';
import { FOOD_PREFERENCE_OPTIONS, FoodPreferenceKey, FoodPreferenceOption } from '../../food-preference.service';

const FOCUSABLE = 'button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])';

/**
 * Pop-up "บอกเราหน่อย คุณชอบอาหารแบบไหน" — เลือกได้หลายข้อ (กดซ้ำ = ยกเลิก), "ไปกันต่อ" กดได้เมื่อเลือก ≥ 1.
 * ไม่บันทึกเอง: ส่ง {@link confirmed} ให้หน้าที่เปิดเป็นคนบันทึก (login → PUT, guest → หน่วยความจำ)
 * แล้วหน้านั้นคุม {@link busy} / {@link errorMessage}. ปิดด้วย X / Esc / backdrop → {@link dismissed} (ไม่บันทึก).
 * a11y: role=dialog, aria-modal, focus trap, คืน focus ให้ element เดิมตอนปิด, ล็อก scroll หน้าหลัง.
 */
@Component({
  selector: 'app-food-preference-dialog',
  standalone: true,
  templateUrl: './food-preference-dialog.component.html',
  styleUrl: './food-preference-dialog.component.css'
})
export class FoodPreferenceDialogComponent implements OnInit, AfterViewInit, OnDestroy {

  /** ค่าที่ติ๊กไว้ก่อน ("ปรับความชอบ" ของผู้ใช้ login) — guest ส่ง null เสมอ */
  @Input() initial: FoodPreferenceKey[] | null = null;
  @Input() busy = false;
  @Input() errorMessage = '';
  @Output() confirmed = new EventEmitter<FoodPreferenceKey[]>();
  @Output() dismissed = new EventEmitter<void>();

  readonly options = FOOD_PREFERENCE_OPTIONS;
  selected = new Set<FoodPreferenceKey>();
  /** รูปไอคอนที่โหลดไม่ได้ → แสดง emoji แทน */
  brokenIcons = new Set<FoodPreferenceKey>();
  bannerBroken = false;
  readonly collage = ['clean', 'stirfry', 'noodle', 'soup', 'fried', 'single'];

  @ViewChild('dialog') dialogRef!: ElementRef<HTMLElement>;

  private previousOverflow = '';
  private previousFocus: HTMLElement | null = null;
  private backdropPressed = false;

  ngOnInit(): void {
    (this.initial ?? []).forEach(k => this.selected.add(k));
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

  submit(): void {
    if (this.busy || this.selected.size === 0) return;
    // เรียงตามลำดับการ์ด (ค่าที่ส่ง backend คงที่ ไม่ขึ้นกับลำดับคลิก)
    this.confirmed.emit(this.options.map(o => o.key).filter(k => this.selected.has(k)));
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
