import { Component, OnDestroy, OnInit } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { NavbarComponent } from '../../../shared/navbar/navbar.component';
import { RecipeDetailView, RecipeIngredientView, RecipeService, safeExternalUrl } from '../../../recipe.service';

const TOAST_MS = 3000;

/**
 * หน้ารายละเอียดเมนู (/menu/:id) — ใครก็เข้าดูได้.
 * หลักการ: ข้อมูลไหนมีให้แสดง ไม่มีให้ซ่อนทั้งส่วน (ไม่แสดงช่องว่าง/placeholder/0/ข้อความแต่ง).
 * toast "บันทึกเมนูที่ชอบแล้ว" เฉพาะตอนมาจากปุ่มถูกใจ (router state likedToast).
 */
@Component({
  selector: 'app-menu-detail',
  standalone: true,
  imports: [RouterLink, NavbarComponent],
  templateUrl: './menu-detail.component.html',
  styleUrls: ['./menu-detail.component.css', './menu-detail-sections.css']
})
export class MenuDetailComponent implements OnInit, OnDestroy {

  recipe: RecipeDetailView | null = null;
  loading = true;
  notFound = false;
  loadError = false;
  toast = '';
  /** รูปที่โหลดไม่ได้ → ซ่อน (แสดงแค่ชื่อ) ไม่ทิ้งวงกลมว่าง */
  heroBroken = false;
  private brokenImages = new Set<string>();

  private sub?: Subscription;
  private toastTimer: ReturnType<typeof setTimeout> | null = null;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private recipes: RecipeService
  ) {}

  ngOnInit(): void {
    const state = this.router.getCurrentNavigation()?.extras.state ?? history.state;
    if (state?.likedToast) {
      this.showToast('บันทึกเมนูที่ชอบแล้ว');
      // ไม่ให้ toast โผล่ซ้ำเมื่อรีเฟรช
      history.replaceState({ ...history.state, likedToast: false }, '');
    }
    this.sub = this.route.paramMap.subscribe(p => this.load(p.get('id') ?? ''));
  }

  ngOnDestroy(): void {
    this.sub?.unsubscribe();
    if (this.toastTimer) clearTimeout(this.toastTimer);
  }

  private load(id: string): void {
    this.loading = true;
    this.heroBroken = false;
    this.brokenImages.clear();
    this.notFound = false;
    this.loadError = false;
    this.recipes.detail(id).subscribe({
      next: (r) => {
        this.recipe = r;
        this.loading = false;
      },
      error: (err: HttpErrorResponse) => {
        this.loading = false;
        this.recipe = null;
        // 404 = ไม่มีเมนูนี้, 400 = id ไม่ใช่ UUID → ถือว่าไม่พบเหมือนกัน
        if (err.status === 404 || err.status === 400) {
          this.notFound = true;
        } else {
          this.loadError = true;
        }
      }
    });
  }

  get hasChips(): boolean {
    return !!this.recipe && (!!this.recipe.calories || this.recipe.highlights.length > 0);
  }

  get nutritionItems(): { label: string; value: number; icon: string }[] {
    const n = this.recipe?.nutrition;
    if (!n) return [];
    return [
      { label: 'Protein', value: n.proteinG, icon: 'protein' },
      { label: 'Carbohydrate', value: n.carbohydrateG, icon: 'carb' },
      { label: 'Fat', value: n.fatG, icon: 'fat' },
    ].filter((x): x is { label: string; value: number; icon: string } => x.value !== null && x.value !== undefined);
  }

  link(ing: RecipeIngredientView): string | null {
    return safeExternalUrl(ing.linkUrl);
  }

  image(ing: RecipeIngredientView): string | null {
    return this.brokenImages.has(ing.ingredientId) ? null : safeExternalUrl(ing.imageUrl);
  }

  onImageError(ing: RecipeIngredientView): void {
    this.brokenImages.add(ing.ingredientId);
  }

  private showToast(message: string): void {
    this.toast = message;
    this.toastTimer = setTimeout(() => (this.toast = ''), TOAST_MS);
  }
}
