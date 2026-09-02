import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterModule } from '@angular/router';
import { AuthService } from '../../../auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './login.component.html',
  styleUrls: ['./login.component.css']
})
export class LoginComponent {

  username = '';
  password = '';
  remember = false;
  errorMessage = '';
  isSubmitting = false;

  constructor(
    private authService: AuthService,
    private router: Router
  ) {}

  submit(): void {
    if (!this.username || !this.password) {
      this.errorMessage = 'กรุณากรอก Username และ Password';
      return;
    }

    this.errorMessage = '';
    this.isSubmitting = true;

    this.authService.login(this.username, this.password).subscribe({
      next: (res) => {
        this.authService.saveToken(res.token); // จะ sync preference ที่ค้างไว้ให้อัตโนมัติ
        this.isSubmitting = false;
        this.router.navigate(['/home']);
      },
      error: () => {
        this.isSubmitting = false;
        this.errorMessage = 'Username หรือ Password ไม่ถูกต้อง';
      }
    });
  }
}