import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';

/** ตัวตนของแอดมินที่ login (GET /api/admin/me) */
export interface AdminMe {
  id: string;
  username: string;
  displayName: string | null;
  avatarUrl: string | null;
  role: 'ADMIN';
}

/** เรื่องที่ต้องจัดการ (กระดิ่ง) — link = หน้าแอดมินที่เกี่ยวข้อง */
export interface AdminNotification {
  key: string;
  title: string;
  detail: string;
  count: number;
  link: string;
  severity: 'warn' | 'info';
}

export interface ProductSourceStatus {
  source: string;
  label: string;
  products: number;
  updatedAt: string | null;
  stale: boolean;
}

/** การ์ด "สถานะข้อมูล" (อ่านอย่างเดียว) */
export interface DataStatus {
  menusUpdatedAt: string | null;
  totalMenus: number;
  recommendedMenus: number;
  hiddenMenus: number;
  menusWithImage: number;
  menusWithoutImage: number;
  recommendedWithoutImage: number;
  products: ProductSourceStatus[];
  ingredientsWithoutGroup: number;
  ingredientsTotal: number;
}

/**
 * API ของระบบแอดมิน (/api/admin/**) — backend ตรวจ role ADMIN ทุกคำขอ (ไม่ login 401, ผู้ใช้ทั่วไป 403).
 * ข้อมูลทุกตัวมาจาก DB จริง; จำนวนคนที่น้อยกว่า 5 มาเป็น { value: null, label: 'น้อยกว่า 5' }
 */
@Injectable({ providedIn: 'root' })
export class AdminService {
  private http = inject(HttpClient);

  me() {
    return this.http.get<AdminMe>('/api/admin/me');
  }

  notifications() {
    return this.http.get<AdminNotification[]>('/api/admin/notifications');
  }

  dataStatus() {
    return this.http.get<DataStatus>('/api/admin/data-status');
  }
}
