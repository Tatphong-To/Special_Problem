import { Component, EventEmitter, Input, OnInit, Output } from '@angular/core';
import { AllergenOptions, AllergyService, AllergyValue, NO_ALLERGIES } from '../../../allergy.service';

/**
 * แถว "อาหารที่แพ้" ในหน้าบัญชีของฉัน.
 * ดู: ป้ายสีแดงอ่อน (ไม่มี → "ไม่มี"). แก้: ป้ายตัวเลือกมาตรฐานกดเลือก/ยกเลิก + ช่องพิมพ์เพิ่มเอง (Enter = เพิ่ม, ✕ = ลบ).
 * บันทึก/ยกเลิกใช้ปุ่มเดิมของหน้า (ส่งค่าใหม่ผ่าน valueChange); backend ตรวจซ้ำ (key, ≤10 รายการ, ≤30 ตัวอักษร).
 */
@Component({
  selector: 'app-allergy-field',
  standalone: true,
  templateUrl: './allergy-field.component.html',
  styleUrl: './allergy-field.component.css'
})
export class AllergyFieldComponent implements OnInit {
  @Input() value: AllergyValue = NO_ALLERGIES;
  @Input() editing = false;
  @Output() valueChange = new EventEmitter<AllergyValue>();

  options: AllergenOptions | null = null;
  draft = '';
  error = '';

  constructor(private allergies: AllergyService) {}

  ngOnInit(): void {
    this.allergies.options().subscribe({ next: o => (this.options = o), error: () => (this.options = null) });
  }

  get maxItems(): number { return this.options?.customMaxItems ?? 10; }
  get maxLength(): number { return this.options?.customMaxLength ?? 30; }

  label(key: string): string {
    return this.options?.items.find(i => i.key === key)?.label ?? key;
  }

  /** ป้ายที่แสดงในโหมดดู (มาตรฐานตามลำดับตัวเลือก แล้วตามด้วยที่เพิ่มเอง) */
  get viewLabels(): string[] {
    const order = this.options?.items.map(i => i.key) ?? [];
    const keys = [...this.value.keys].sort((a, b) => order.indexOf(a) - order.indexOf(b));
    return [...keys.map(k => this.label(k)), ...this.value.custom];
  }

  selected(key: string): boolean {
    return this.value.keys.includes(key);
  }

  toggle(key: string): void {
    const keys = this.selected(key) ? this.value.keys.filter(k => k !== key) : [...this.value.keys, key];
    this.emit({ ...this.value, keys });
  }

  add(): void {
    const v = this.draft.trim().replace(/\s+/g, ' ');
    this.error = '';
    if (!v) return;
    if ([...v].length > this.maxLength) { this.error = `แต่ละรายการยาวไม่เกิน ${this.maxLength} ตัวอักษร`; return; }
    if (this.value.custom.some(c => c === v)) { this.draft = ''; return; }
    if (this.value.custom.length >= this.maxItems) { this.error = `เพิ่มเองได้ไม่เกิน ${this.maxItems} รายการ`; return; }
    this.emit({ ...this.value, custom: [...this.value.custom, v] });
    this.draft = '';
  }

  onKeydown(e: KeyboardEvent): void {
    if (e.key === 'Enter') {
      e.preventDefault();   // ไม่ส่งฟอร์มของหน้า
      e.stopPropagation();
      this.add();
    }
  }

  remove(item: string): void {
    this.error = '';
    this.emit({ ...this.value, custom: this.value.custom.filter(c => c !== item) });
  }

  private emit(v: AllergyValue): void {
    this.value = v;
    this.valueChange.emit(v);
  }
}
