import React from 'react';
import { Button, Result } from 'antd';

interface LazyChunkErrorBoundaryProps {
  resetKey: string;
  children: React.ReactNode;
}

interface LazyChunkErrorBoundaryState {
  hasError: boolean;
  isChunkError: boolean;
}

const CHUNK_ERROR_PATTERNS = [
  'Failed to fetch dynamically imported module',
  'Loading chunk',
  'Importing a module script failed',
  'error loading dynamically imported module',
];

function matchesChunkError(error: Error): boolean {
  const msg = error?.message || '';
  return CHUNK_ERROR_PATTERNS.some((pattern) => msg.includes(pattern));
}

export class LazyChunkErrorBoundary extends React.Component<
  LazyChunkErrorBoundaryProps,
  LazyChunkErrorBoundaryState
> {
  state: LazyChunkErrorBoundaryState = { hasError: false, isChunkError: false };

  static getDerivedStateFromError(error: Error): LazyChunkErrorBoundaryState {
    return { hasError: true, isChunkError: matchesChunkError(error) };
  }

  componentDidUpdate(prevProps: LazyChunkErrorBoundaryProps): void {
    if (prevProps.resetKey !== this.props.resetKey && this.state.hasError) {
      this.setState({ hasError: false, isChunkError: false });
    }
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="alop-panel" style={{ padding: 24 }}>
          <Result
            status={this.state.isChunkError ? 'info' : 'error'}
            title={this.state.isChunkError ? '系统已发布新版本' : '模块加载失败'}
            subTitle={
              this.state.isChunkError
                ? '当前标签页缓存的是旧版本入口，请刷新页面以加载最新模块。'
                : '渲染当前控制台时出现异常，请刷新页面重试。'
            }
            extra={
              <Button type="primary" onClick={() => window.location.reload()}>
                立即刷新页面
              </Button>
            }
          />
        </div>
      );
    }
    return this.props.children;
  }
}
