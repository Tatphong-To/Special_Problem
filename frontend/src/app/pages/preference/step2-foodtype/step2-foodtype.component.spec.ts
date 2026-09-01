import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Step2FoodtypeComponent } from './step2-foodtype.component';

describe('Step2FoodtypeComponent', () => {
  let component: Step2FoodtypeComponent;
  let fixture: ComponentFixture<Step2FoodtypeComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Step2FoodtypeComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(Step2FoodtypeComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
