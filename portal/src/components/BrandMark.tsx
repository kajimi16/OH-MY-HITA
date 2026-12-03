interface BrandMarkProps {
  className?: string
  size?: number
}

/**
 * 忠实还原 OH-MY-HITA 官方应用图标（public/logo-hita.png）的几何七巧板「H」标志：
 * 统一鲜蓝 (#2552FF) 拼合七巧板斜切纹理 + 右下橙红 (#FF5A26) / 暖黄 (#FFB800) 模块。
 */
export function BrandMark({ className = '', size = 28 }: BrandMarkProps) {
  const blueSeam = 'rgba(255, 255, 255, 0.26)'
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 100 100"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-hidden="true"
    >
      {/* 左上顶块（平顶 + 45° 右下斜切） */}
      <polygon
        points="22,12 39,12 39,38 22,20"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 左中主三角块（斜边从左上延伸至横梁中点） */}
      <polygon
        points="22,20 50,50 22,50"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 中间横梁倒三角（与官方图标完全一致的倒 V 拼缝） */}
      <polygon
        points="39,38 61,38 50,50"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 右上斜顶三角块 */}
      <polygon
        points="61,8 73,20 61,38"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 右中斜切主块（斜边从横梁中点延伸至右上） */}
      <polygon
        points="50,50 73,20 78,25 78,50"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 左下上段梯形 */}
      <polygon
        points="22,50 39,50 39,60 22,76"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 左下尾端斜切三角 */}
      <polygon
        points="22,76 39,60 39,93"
        fill="#2552FF"
        stroke={blueSeam}
        strokeWidth="0.65"
        strokeLinejoin="miter"
      />
      {/* 右下橙红插件块 */}
      <polygon points="61,50 78,50 78,77 61,61" fill="#FF5A26" />
      {/* 右下暖黄插件块 */}
      <polygon points="61,61 78,77 78,88 61,88" fill="#FFB800" />
    </svg>
  )
}
