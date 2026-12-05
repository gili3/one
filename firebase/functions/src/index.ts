import { initializeApp } from 'firebase-admin/app';

initializeApp();

export * from './triggers';
export * from './admin';
export * from './account';
export * from './suggestions';
export * from './uploads';
export * from './cleanup';
