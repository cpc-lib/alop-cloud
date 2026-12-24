import React from 'react';

export interface ConsoleHeaderProps {
  icon: React.ReactNode;
  title: string;
  code?: string;
  description: string;
  actions?: React.ReactNode;
}

export const ConsoleHeader: React.FC<ConsoleHeaderProps> = ({
  icon,
  title,
  code,
  description,
  actions,
}) => (
  <div className="alop-console-head">
    <div className="alop-console-head-left">
      <span className="alop-console-icon" aria-hidden="true">
        {icon}
      </span>
      <div style={{ minWidth: 0 }}>
        <div className="alop-console-title-row">
          <h2 className="alop-console-title">{title}</h2>
          {code && <span className="alop-console-code">{code}</span>}
        </div>
        <p className="alop-console-desc">{description}</p>
      </div>
    </div>
    {actions && <div className="alop-console-actions">{actions}</div>}
  </div>
);
