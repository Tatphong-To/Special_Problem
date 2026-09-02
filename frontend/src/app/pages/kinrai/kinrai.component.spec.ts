import { ComponentFixture, TestBed } from '@angular/core/testing';

import { KinraiComponent } from './kinrai.component';

describe('KinraiComponent', () => {
  let component: KinraiComponent;
  let fixture: ComponentFixture<KinraiComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [KinraiComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(KinraiComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
