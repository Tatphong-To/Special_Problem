import { MenuImageComponent } from '../../../shared/menu-image/menu-image.component';
import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { NavbarComponent } from '../../../shared/navbar/navbar.component';
import { ArtImageComponent } from '../../../shared/art-image/art-image.component';
import { AnalysisConfig, AnalysisService, GROUP_CLASS, ReviewView, shiftDate } from '../../../analysis.service';
import { formatThaiDate } from '../../../history.service';
import { AnalysisDialogComponent } from './analysis-dialog.component';

/**
 * ตรวจสอบเมนูที่บันทึก (/analysis/review, ต้อง login): เมนูที่ถูกใจของวันที่เลือก (เวลาไทย) + มื้อ + หมู่อาหาร,
 * ภาพรวม 5 หมู่ และปุ่มเปิด pop-up วิเคราะห์ (กดไม่ได้ถ้าไม่มีรายการ)
 */
@Component({
  selector: 'app-analysis-review',
  standalone: true,
  imports: [MenuImageComponent, NavbarComponent, RouterLink, ArtImageComponent, AnalysisDialogComponent],
  templateUrl: './analysis-review.component.html',
  styleUrls: ['../analysis-shared.css', './analysis-review.component.css']
})
export class AnalysisReviewComponent implements OnInit, OnDestroy {

  private analyses = inject(AnalysisService);
  private router = inject(Router);
  private subs = new Subscription();

  readonly groupClass = GROUP_CLASS;
  config: AnalysisConfig | null = null;
  dates: { value: string; label: string }[] = [];
  date = '';

  review: ReviewView | null = null;
  loading = true;
  loadError = false;
  dialogOpen = false;

  ngOnInit(): void {
    this.subs.add(this.analyses.config().subscribe({
      next: c => {
        this.config = c;
        this.date = c.today;
        this.dates = Array.from({ length: c.reviewDays }, (_, i) => {
          const value = shiftDate(c.today, -i);
          return { value, label: i === 0 ? 'วันนี้' : i === 1 ? 'เมื่อวาน' : formatThaiDate(value) };
        });
        this.load();
      },
      error: () => { this.loading = false; this.loadError = true; }
    }));
  }

  ngOnDestroy(): void {
    this.subs.unsubscribe();
  }

  onDateChange(value: string): void {
    this.date = value;
    this.load();
  }

  get dayWord(): string {
    return this.review?.today ? 'วันนี้' : 'วันที่ ' + formatThaiDate(this.review?.date ?? this.date);
  }

  label(key: string): string {
    return this.config?.foodGroups.find(g => g.key === key)?.label ?? key;
  }

  openDialog(): void {
    if (this.review?.count) this.dialogOpen = true;
  }

  onStarted(id: string): void {
    this.dialogOpen = false;
    this.router.navigate(['/analysis/processing', id]);
  }

  private load(): void {
    this.loading = true;
    this.loadError = false;
    const date = this.date;
    this.subs.add(this.analyses.review(date).subscribe({
      next: r => { if (date === this.date) { this.review = r; this.loading = false; } },
      error: () => { if (date === this.date) { this.review = null; this.loading = false; this.loadError = true; } }
    }));
  }
}
