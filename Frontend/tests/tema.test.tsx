import { afterEach, expect, it } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { BotonTema } from '../src/shared/tema';

afterEach(() => { localStorage.clear(); document.documentElement.classList.remove('dark'); });

it('cambia entre modo claro y oscuro y recuerda la elección', () => {
  render(<BotonTema />);
  expect(localStorage.length).toBe(0);
  fireEvent.click(screen.getByRole('button', { name: 'Cambiar a modo oscuro' }));
  expect(document.documentElement.classList.contains('dark')).toBe(true);
  expect(localStorage.getItem('tema')).toBe('oscuro');
  fireEvent.click(screen.getByRole('button', { name: 'Cambiar a modo claro' }));
  expect(document.documentElement.classList.contains('dark')).toBe(false);
  expect(localStorage.getItem('tema')).toBe('claro');
});
