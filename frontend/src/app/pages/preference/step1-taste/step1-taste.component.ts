import { Component } from '@angular/core';
import { Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { PreferenceService } from '../../../preference.service';

interface TasteOption {
  key: string;
  label: string;
}

@Component({
  selector: 'app-step1-taste',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './step1-taste.component.html',
  styleUrls: ['./step1-taste.component.css']
})
export class Step1TasteComponent {

  tasteOptions: TasteOption[] = [
    { key: 'spicy',  label: 'เผ็ด' },
    { key: 'sour',   label: 'เปรี้ยว' },
    { key: 'sweet',  label: 'หวาน' },
    { key: 'salty',  label: 'เค็ม' },
    { key: 'mild',   label: 'กลมกล่อม' },
  ];

  constructor(
    public preferenceService: PreferenceService,
    private router: Router
  ) {}

  toggle(key: string): void {
    this.preferenceService.toggleTaste(key);
  }

  isSelected(key: string): boolean {
    return this.preferenceService.isTasteSelected(key);
  }

  skip(): void {
    this.router.navigate(['/onboarding/step2']);
  }

  next(): void {
    this.router.navigate(['/onboarding/step2']);
  }
}