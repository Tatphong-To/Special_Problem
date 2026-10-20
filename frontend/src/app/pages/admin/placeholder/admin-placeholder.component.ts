import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

/** หน้าแอดมินที่ยังไม่เปิดใช้ (ทำทีละขั้น) */
@Component({
  selector: 'app-admin-placeholder',
  standalone: true,
  template: `<section class="soon"><h2>{{ title }}</h2><p>ส่วนนี้กำลังพัฒนา</p></section>`,
  styles: [`.soon{ background:var(--adm-card); border-radius:var(--adm-radius); box-shadow:var(--adm-shadow); padding:32px; }
            h2{ margin:0 0 6px; font-size:20px; color:var(--adm-red-800); } p{ margin:0; color:var(--adm-muted); }`]
})
export class AdminPlaceholderComponent {
  readonly title = inject(ActivatedRoute).snapshot.data['title'] ?? '';
}
