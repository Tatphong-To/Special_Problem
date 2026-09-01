import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Step1TasteComponent } from './step1-taste.component';

describe('Step1TasteComponent', () => {
  let component: Step1TasteComponent;
  let fixture: ComponentFixture<Step1TasteComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Step1TasteComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(Step1TasteComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
