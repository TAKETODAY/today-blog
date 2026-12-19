import React, { useRef } from 'react';
import styles from './index.less';

const MIN_COLUMN_WIDTH = 88;
const MAX_COLUMN_WIDTH = 720;
const KEYBOARD_STEP = 16;

interface ColumnResizeHandleProps {
  label: string;
  width: number;
  onResize: (width: number) => void;
}

export default function ColumnResizeHandle({ label, width, onResize }: ColumnResizeHandleProps) {
  const drag = useRef<{ startX: number; startWidth: number }>();
  const resize = (nextWidth: number) => {
    onResize(Math.min(MAX_COLUMN_WIDTH, Math.max(MIN_COLUMN_WIDTH, nextWidth)));
  };
  const resizeFromPointer = (event: React.PointerEvent<HTMLSpanElement>) => {
    if (drag.current && event.currentTarget.hasPointerCapture(event.pointerId)) {
      resize(drag.current.startWidth + event.clientX - drag.current.startX);
    }
  };

  return <span
      role="separator"
      tabIndex={0}
      aria-orientation="vertical"
      aria-label={label}
      aria-valuemin={MIN_COLUMN_WIDTH}
      aria-valuemax={MAX_COLUMN_WIDTH}
      aria-valuenow={width}
      className={styles.resizeHandle}
      onPointerDown={event => {
        if (event.button !== 0 || !event.isPrimary) {
          return;
        }
        event.preventDefault();
        event.currentTarget.focus({ preventScroll: true });
        event.currentTarget.setPointerCapture(event.pointerId);
        drag.current = { startX: event.clientX, startWidth: width };
      }}
      onPointerMove={resizeFromPointer}
      onPointerUp={resizeFromPointer}
      onLostPointerCapture={() => {
        drag.current = undefined;
      }}
      onKeyDown={event => {
        if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
          event.preventDefault();
          resize(width + (event.key === 'ArrowRight' ? KEYBOARD_STEP : -KEYBOARD_STEP));
        }
      }}
  />;
}
