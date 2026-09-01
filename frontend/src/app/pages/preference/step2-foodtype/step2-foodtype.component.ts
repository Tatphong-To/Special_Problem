import { Component } from '@angular/core';
import { Router } from '@angular/router';
import { CommonModule } from '@angular/common';
import { PreferenceService } from '../../../preference.service';

interface FoodTypeOption {
  key: string;
  label: string;
  imageUrl: string;
}

@Component({
  selector: 'app-step2-foodtype',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './step2-foodtype.component.html',
  styleUrls: ['./step2-foodtype.component.css']
})
export class Step2FoodtypeComponent {

  foodTypeOptions: FoodTypeOption[] = [
    { key: 'single',  label: 'จานเดี่ยว',  imageUrl: 'images/food-types/single.jpg' },
    { key: 'noodle',  label: 'ก๋วยเตี๋ยว', imageUrl: 'images/food-types/noodle.jpg' },
    { key: 'clean',   label: 'คลีน',       imageUrl: 'images/food-types/clean.jpg' },
    { key: 'fried',   label: 'ของทอด',     imageUrl: 'images/food-types/fried.jpg' },
    { key: 'stirfry', label: 'ผัด',        imageUrl: 'images/food-types/stirfry.jpg' },
    { key: 'soup',    label: 'ต้ม/แกง',    imageUrl: 'images/food-types/soup.jpg' },
  ];

  constructor(
    public preferenceService: PreferenceService,
    private router: Router
  ) {}

  toggle(key: string): void {
    this.preferenceService.toggleFoodType(key);
  }

  isSelected(key: string): boolean {
    return this.preferenceService.isFoodTypeSelected(key);
  }

  skip(): void {
    this.router.navigate(['/onboarding/step3']);
  }

  next(): void {
    this.router.navigate(['/onboarding/step3']);
  }

  back(): void {
    this.router.navigate(['/onboarding/step1']);
  }
}