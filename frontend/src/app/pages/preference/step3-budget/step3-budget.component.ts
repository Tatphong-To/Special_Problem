import { Component } from '@angular/core';
import { Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { PreferenceService } from '../../../preference.service';
import { AuthService } from '../../../auth.service'; 

interface BudgetOption {
  key: string;
  label: string;
}

@Component({
  selector: 'app-step3-budget',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './step3-budget.component.html',
  styleUrls: ['./step3-budget.component.css']
})
export class Step3BudgetComponent {

  budgetOptions: BudgetOption[] = [
    { key: 'under50',   label: 'ต่ำกว่า 50 บาท' },
    { key: '50to100',   label: '50-100 บาท' },
    { key: 'over100',   label: 'มากกว่า100 บาท' },
    { key: 'unlimited', label: 'ไม่จำกัด' },
  ];

  constructor(
    public preferenceService: PreferenceService,
    private authService: AuthService,
    private router: Router
  ) {}

  select(key: string): void {
    this.preferenceService.setBudget(key);
  }

  isSelected(key: string): boolean {
    return this.preferenceService.isBudgetSelected(key);
  }

  back(): void {
    this.router.navigate(['/onboarding/step2']);
  }

  /**
   * จบขั้นตอนแล้ว "เข้าหน้าเมนู/หน้าแรกเสมอ" ไม่บังคับ login
   * - login อยู่แล้ว → sync ค่าที่เก็บไว้ขึ้น backend ทันที
   * - ยังไม่ login → ค่ายังอยู่ใน localStorage เฉยๆ รอจนกว่าผู้ใช้จะกด login เอง
   *   (ตอนนั้น syncToBackend() จะถูกเรียกจาก login flow แทน)
   */
  finish(): void {
    if (this.authService.isLoggedIn()) {
      this.preferenceService.syncToBackend();
    }
    this.router.navigate(['/home']); 
  }

  skip(): void {
    this.finish();
  }
}