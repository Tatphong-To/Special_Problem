import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';

export type DashboardRange = '1d' | '7d';

export interface DashboardBadge { label: string; tone: 'good' | 'warn' | 'bad' | 'low' | string; }

/** GET /api/users/me/dashboard — ค่าที่ไม่มีข้อมูลเป็น null (แสดง "-") */
export interface DashboardView {
  range: DashboardRange;
  rangeLabel: string;
  from: string;
  to: string;
  /** เคยวิเคราะห์สำเร็จอย่างน้อย 1 ครั้ง — false = empty state ทั้งหน้า */
  hasAnyAnalysis: boolean;
  daysWithData: number;
  score: number | null;
  maxScore: number;
  level: DashboardBadge | null;
  foodGroups: { count: number; max: number;
                dots: { key: string; label: string; present: boolean; daysPresent: number }[] } | null;
  groupStatus: DashboardBadge | null;
  mealCount: number | null;
  /** วาดตามที่ได้รับ — สลับเป็นปริมาณสารอาหารจริงได้โดยไม่ต้องแก้หน้าเว็บ */
  nutrients: { key: string; label: string; percent: number | null; detailText: string; status: DashboardBadge | null }[];
  nutrientBasis: string;
  nutrientNote: string | null;
  latestAnalysisId: string | null;
  advice: string | null;
  adviceSource: string | null;
}

@Injectable({ providedIn: 'root' })
export class DashboardService {

  constructor(private http: HttpClient) {}

  get(range: DashboardRange) {
    return this.http.get<DashboardView>('/api/users/me/dashboard', { params: { range } });
  }
}
