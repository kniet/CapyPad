import { Routes } from '@angular/router';
import { signedInGuard, signedOutGuard } from './auth/auth.guard';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [signedOutGuard],
    loadComponent: () => import('./login/login-page').then((m) => m.LoginPage),
  },
  {
    path: 'settings/categories',
    canActivate: [signedInGuard],
    loadComponent: () => import('./settings/categories-page').then((m) => m.CategoriesPage),
  },
  {
    path: 'settings',
    canActivate: [signedInGuard],
    loadComponent: () => import('./settings/settings-page').then((m) => m.SettingsPage),
  },
  {
    path: 'notes/:noteId',
    canActivate: [signedInGuard],
    loadComponent: () => import('./notes/note-page').then((m) => m.NotePage),
  },
  {
    path: '',
    canActivate: [signedInGuard],
    loadComponent: () => import('./notes/notes-page').then((m) => m.NotesPage),
  },
  { path: '**', redirectTo: '' },
];
