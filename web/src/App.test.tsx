import { render, screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { App } from './App';

test('App rendert genau eine main-Landmarke mit ihren Kindern', () => {
  render(
    <App>
      <span data-testid="child" />
    </App>,
  );
  expect(screen.getAllByRole('main')).toHaveLength(1);
  expect(screen.getByRole('main')).toContainElement(screen.getByTestId('child'));
});
