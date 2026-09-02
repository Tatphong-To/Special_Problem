import { Routes } from '@angular/router';
import { KinraiComponent } from './pages/kinrai/kinrai.component';
import { Step3BudgetComponent } from './pages/preference/step3-budget/step3-budget.component';
import { Step2FoodtypeComponent } from './pages/preference/step2-foodtype/step2-foodtype.component';
import { Step1TasteComponent } from './pages/preference/step1-taste/step1-taste.component';
import { HomeComponent } from './pages/homes/home/home.component';
import { RandomComponent } from './pages/homes/random/random.component';
import { ReccommendComponent } from './pages/homes/reccommend/reccommend.component';
import { HistoryComponent } from './pages/homes/history/history.component';
import { AnalysisComponent } from './pages/homes/analysis/analysis.component';
import { LoginComponent } from './pages/homes/login/login.component';
import { RegisterComponent } from './pages/homes/register/register.component';

export const routes: Routes = [
  { path: '', component: KinraiComponent },
  {
    path: 'preference', loadComponent: () =>
      import('./pages/preference/step1-taste/step1-taste.component').then(
        m => m.Step1TasteComponent)
  },
  { path: 'onboarding/step1', component: Step1TasteComponent },
  { path: 'onboarding/step2', component: Step2FoodtypeComponent },
  { path: 'onboarding/step3', component: Step3BudgetComponent },
  { path: 'home', component: HomeComponent },
  { path: 'random-menu', component: RandomComponent },
  { path: 'ask-ai', component: ReccommendComponent},
  {path: 'history', component: HistoryComponent},
  {path: 'analysis', component: AnalysisComponent},
  { path: 'login', component: LoginComponent },
  { path: 'signup', component: RegisterComponent }
]; 
