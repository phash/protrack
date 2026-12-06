import type { JSX, ReactNode } from 'react';

export function App(props: { children?: ReactNode }): JSX.Element {
  return <main>{props.children}</main>;
}
