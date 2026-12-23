import { useEffect, useRef, useState, type ReactNode } from 'react';

const CHUNK = 48;

/**
 * 大列表按块渲染：滚动到附近才创建该块的内容（2000 个节点一次性创建约需 4 秒）。
 * 各块自己持有显示状态，展开新块不会重渲已显示的部分。
 */
export function LazyChunks<T>({
  items,
  chunkHeight,
  render,
}: {
  items: T[];
  /** 未渲染块的占位高度估值 */
  chunkHeight: number;
  render: (item: T) => ReactNode;
}) {
  const chunks: ReactNode[] = [];
  for (let i = 0; i < items.length; i += CHUNK) {
    chunks.push(
      <Chunk key={i} eager={i === 0} height={chunkHeight}>
        {() => items.slice(i, i + CHUNK).map(render)}
      </Chunk>
    );
  }
  return <>{chunks}</>;
}

function Chunk({
  eager,
  height,
  children,
}: {
  eager: boolean;
  height: number;
  children: () => ReactNode;
}) {
  const [shown, setShown] = useState(eager);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (shown || !ref.current) return;
    const io = new IntersectionObserver(
      (es) => es.some((e) => e.isIntersecting) && setShown(true),
      {
        // 须指定滚动容器，否则嵌套滚动时 rootMargin 不生效
        root: ref.current.closest('.overflow-auto'),
        rootMargin: '800px',
      }
    );
    io.observe(ref.current);
    return () => io.disconnect();
  }, [shown]);
  return shown ? <>{children()}</> : <div ref={ref} style={{ height, gridColumn: '1 / -1' }} />;
}
