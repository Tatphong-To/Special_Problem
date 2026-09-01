import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { PreferenceService } from './preference.service';

const TOKEN_KEY = 'kinrai_jwt_token';

@Injectable({ providedIn: 'root' })
export class AuthService {

  constructor(
    private http: HttpClient,
    private preferenceService: PreferenceService
  ) {}

  isLoggedIn(): boolean {
    return !!localStorage.getItem(TOKEN_KEY);
  }

  getToken(): string | null {
    return localStorage.getItem(TOKEN_KEY);
  }

  login(username: string, password: string) {
    return this.http.post<{ token: string }>('/api/auth/login', { username, password });
  }

  /**
   * เรียกหลังจาก login().subscribe() สำเร็จ ในหน้า login component
   * เช่น:
   *   this.authService.login(u, p).subscribe(res => {
   *     this.authService.saveToken(res.token);
   *   });
   */
  saveToken(token: string): void {
    localStorage.setItem(TOKEN_KEY, token);
    this.preferenceService.syncToBackend(); // ส่ง preference ที่ค้างไว้ (ถ้ามี) ขึ้น backend ทันที
  }

  logout(): void {
    localStorage.removeItem(TOKEN_KEY);
  }
}