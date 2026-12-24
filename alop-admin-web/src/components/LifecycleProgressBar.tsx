import React from 'react';
import { Check, WarningCircle } from '@phosphor-icons/react';

export type StepVisualState = 'done' | 'active' | 'pending' | 'error';

export interface LifecycleStepItem {
  key: string;
  label: string;
  domain?: string;
  caption?: string;
  state: StepVisualState;
  onClick?: () => void;
}

interface LifecycleProgressBarProps {
  title: string;
  subtitle?: string;
  steps: LifecycleStepItem[];
  compact?: boolean;
}

export const LifecycleProgressBar: React.FC<LifecycleProgressBarProps> = ({
  title,
  steps,
}) => {
  const doneCount = steps.filter((s) => s.state === 'done').length;
  const activeCount = steps.filter((s) => s.state === 'active').length;
  const percent =
    steps.length === 0
      ? 0
      : Math.min(100, Math.round(((doneCount + activeCount * 0.5) / steps.length) * 100));

  return (
    <div data-testid="lifecycle-progress-bar" className="alop-ribbon">
      <div className="alop-ribbon-top">
        <span className="alop-ribbon-title">{title}</span>
        <div className="alop-ribbon-meta">
          <span>
            已完成 {doneCount}/{steps.length} 阶段
          </span>
          <span className={`alop-pct-badge${percent === 100 ? ' is-done' : ''}`}>
            {percent}%
          </span>
        </div>
      </div>

      <div className="alop-ribbon-steps">
        {steps.map((step, idx) => (
          <div
            key={step.key}
            onClick={step.onClick}
            role={step.onClick ? 'button' : undefined}
            tabIndex={step.onClick ? 0 : undefined}
            onKeyDown={(e) => {
              if (step.onClick && (e.key === 'Enter' || e.key === ' ')) {
                e.preventDefault();
                step.onClick();
              }
            }}
            className={`alop-ribbon-step is-${step.state}`}
          >
            <span className="alop-ribbon-dot" aria-hidden="true">
              {step.state === 'done' ? (
                <Check size={12} weight="bold" />
              ) : step.state === 'error' ? (
                <WarningCircle size={12} weight="bold" />
              ) : (
                idx + 1
              )}
            </span>
            <div className="alop-ribbon-copy">
              <span className="alop-ribbon-label">{step.label}</span>
              {step.caption && (
                <span className="alop-ribbon-sub" title={step.caption}>
                  {step.caption}
                </span>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
};
