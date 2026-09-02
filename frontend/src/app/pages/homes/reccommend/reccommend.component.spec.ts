import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ReccommendComponent } from './reccommend.component';

describe('ReccommendComponent', () => {
  let component: ReccommendComponent;
  let fixture: ComponentFixture<ReccommendComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReccommendComponent]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ReccommendComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
