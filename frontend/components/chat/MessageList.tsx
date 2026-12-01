"use client";

import { useEffect, useRef } from "react";
import styles from "./MessageList.module.css";

export interface MessageListProps {
  children: React.ReactNode;
}

/** Scrollable message area with auto-scroll-to-bottom.
 *
 * Only scrolls when new messages are appended (child count grows),
 * never overriding an active user scroll position (D-45).
 */
export function MessageList({ children }: MessageListProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const previousChildCountRef = useRef<number>(0);

  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;

    const currentChildCount = el.querySelectorAll(
      ".message-item, [role='button'], [role='textbox']"
    ).length;

    const prefersReducedMotion = window.matchMedia(
      "(prefers-reduced-motion: reduce)"
    ).matches;

    /* Only auto-scroll when a new message was added (child count grew) and
     * the user was already near the bottom. */
    const isNearBottom =
      el.scrollHeight - el.scrollTop - el.clientHeight < 100;
    if (currentChildCount > previousChildCountRef.current && isNearBottom) {
      el.scrollTo({
        top: el.scrollHeight,
        behavior: prefersReducedMotion ? "auto" : "smooth",
      });
    }

    previousChildCountRef.current = currentChildCount;
  }, [children]);

  return (
    <div ref={containerRef} className={styles.list} aria-live="polite" role="log">
      <div className={styles.inner}>{children}</div>
    </div>
  );
}
