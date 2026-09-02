import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Step3BudgetComponent } from './step3-budget.component';

describe('Step3BudgetComponent', () => {
  let component: Step3BudgetComponent;
  let fixture: ComponentFixture<Step3BudgetComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Step3BudgetComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(Step3BudgetComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
