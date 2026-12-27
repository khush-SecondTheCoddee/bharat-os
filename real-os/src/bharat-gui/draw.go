package main

import (
	"math"
)

type Rect struct {
	X, Y, W, H int
}

func (r Rect) Contains(px, py int) bool {
	return px >= r.X && px < r.X+r.W && py >= r.Y && py < r.Y+r.H
}

// Canvas renders into a 32-bit little-endian BGRX byte buffer matching /dev/fb0.
type Canvas struct {
	W, H, Stride int
	Buf          []byte
}

func NewCanvas(w, h, stride int) *Canvas {
	return &Canvas{
		W:      w,
		H:      h,
		Stride: stride,
		Buf:    make([]byte, stride*h),
	}
}

func rgb(r, g, b uint8) uint32 {
	return uint32(r)<<16 | uint32(g)<<8 | uint32(b)
}

func hex(v uint32) uint32 { return v & 0xFFFFFF }

func (c *Canvas) setPixel(x, y int, col uint32) {
	if x < 0 || y < 0 || x >= c.W || y >= c.H {
		return
	}
	i := y*c.Stride + x*4
	c.Buf[i] = byte(col)
	c.Buf[i+1] = byte(col >> 8)
	c.Buf[i+2] = byte(col >> 16)
	c.Buf[i+3] = 0xFF
}

func (c *Canvas) blendPixel(x, y int, col uint32, alpha uint8) {
	if x < 0 || y < 0 || x >= c.W || y >= c.H || alpha == 0 {
		return
	}
	if alpha == 255 {
		c.setPixel(x, y, col)
		return
	}
	i := y*c.Stride + x*4
	a := int(alpha)
	inv := 255 - a
	c.Buf[i] = byte((int(col&0xFF)*a + int(c.Buf[i])*inv) / 255)
	c.Buf[i+1] = byte((int((col>>8)&0xFF)*a + int(c.Buf[i+1])*inv) / 255)
	c.Buf[i+2] = byte((int((col>>16)&0xFF)*a + int(c.Buf[i+2])*inv) / 255)
	c.Buf[i+3] = 0xFF
}

func (c *Canvas) FillRect(x, y, w, h int, col uint32, alpha uint8) {
	x0, y0 := maxInt(0, x), maxInt(0, y)
	x1, y1 := minInt(c.W, x+w), minInt(c.H, y+h)
	for py := y0; py < y1; py++ {
		if alpha == 255 {
			row := py * c.Stride
			b, g, r := byte(col), byte(col>>8), byte(col>>16)
			for px := x0; px < x1; px++ {
				i := row + px*4
				c.Buf[i] = b
				c.Buf[i+1] = g
				c.Buf[i+2] = r
				c.Buf[i+3] = 0xFF
			}
		} else {
			for px := x0; px < x1; px++ {
				c.blendPixel(px, py, col, alpha)
			}
		}
	}
}

func (c *Canvas) FillRoundRect(x, y, w, h, rad int, col uint32, alpha uint8) {
	if rad <= 0 {
		c.FillRect(x, y, w, h, col, alpha)
		return
	}
	if rad*2 > w {
		rad = w / 2
	}
	if rad*2 > h {
		rad = h / 2
	}
	r2 := rad * rad
	for py := maxInt(0, y); py < minInt(c.H, y+h); py++ {
		for px := maxInt(0, x); px < minInt(c.W, x+w); px++ {
			dx, dy := 0, 0
			if px < x+rad {
				dx = x + rad - px
			} else if px >= x+w-rad {
				dx = px - (x + w - rad - 1)
			}
			if py < y+rad {
				dy = y + rad - py
			} else if py >= y+h-rad {
				dy = py - (y + h - rad - 1)
			}
			if dx*dx+dy*dy <= r2 {
				c.blendPixel(px, py, col, alpha)
			}
		}
	}
}

func (c *Canvas) StrokeRoundRect(x, y, w, h, rad int, col uint32, alpha uint8) {
	if rad <= 0 {
		c.FillRect(x, y, w, 1, col, alpha)
		c.FillRect(x, y+h-1, w, 1, col, alpha)
		c.FillRect(x, y, 1, h, col, alpha)
		c.FillRect(x+w-1, y, 1, h, col, alpha)
		return
	}
	outer := rad * rad
	inner := (rad - 2) * (rad - 2)
	for py := maxInt(0, y); py < minInt(c.H, y+h); py++ {
		for px := maxInt(0, x); px < minInt(c.W, x+w); px++ {
			onEdge := py == y || py == y+h-1 || px == x || px == x+w-1
			dx, dy := 0, 0
			if px < x+rad {
				dx = x + rad - px
			} else if px >= x+w-rad {
				dx = px - (x + w - rad - 1)
			}
			if py < y+rad {
				dy = y + rad - py
			} else if py >= y+h-rad {
				dy = py - (y + h - rad - 1)
			}
			if dx == 0 && dy == 0 {
				if onEdge {
					c.blendPixel(px, py, col, alpha)
				}
			} else {
				d2 := dx*dx + dy*dy
				if d2 <= outer && d2 >= inner {
					c.blendPixel(px, py, col, alpha)
				}
			}
		}
	}
}

func (c *Canvas) FillCircle(cx, cy, r int, col uint32, alpha uint8) {
	r2 := r * r
	for py := maxInt(0, cy-r); py <= minInt(c.H-1, cy+r); py++ {
		dy := py - cy
		for px := maxInt(0, cx-r); px <= minInt(c.W-1, cx+r); px++ {
			dx := px - cx
			if dx*dx+dy*dy <= r2 {
				c.blendPixel(px, py, col, alpha)
			}
		}
	}
}

func (c *Canvas) StrokeCircle(cx, cy, r, thickness int, col uint32, alpha uint8) {
	outer := r * r
	inner := (r - thickness) * (r - thickness)
	for py := maxInt(0, cy-r); py <= minInt(c.H-1, cy+r); py++ {
		dy := py - cy
		for px := maxInt(0, cx-r); px <= minInt(c.W-1, cx+r); px++ {
			dx := px - cx
			d2 := dx*dx + dy*dy
			if d2 <= outer && d2 >= inner {
				c.blendPixel(px, py, col, alpha)
			}
		}
	}
}

func (c *Canvas) DrawText(x, y, scale int, col uint32, text string) {
	if scale < 1 {
		scale = 1
	}
	cx := x
	for i := 0; i < len(text); i++ {
		ch := text[i]
		if ch == '\n' {
			y += 9 * scale
			cx = x
			continue
		}
		if ch < 32 || ch > 126 {
			ch = '?'
		}
		glyph := font5x7[ch-32]
		for row := 0; row < 7; row++ {
			bits := glyph[row]
			for colIdx := 0; colIdx < 5; colIdx++ {
				if (bits>>(4-colIdx))&1 == 1 {
					c.FillRect(cx+colIdx*scale, y+row*scale, scale, scale, col, 255)
				}
			}
		}
		cx += 6 * scale
	}
}

func TextWidth(scale int, text string) int {
	if len(text) == 0 {
		return 0
	}
	return len(text)*6*scale - scale
}

func (c *Canvas) DrawCenteredText(r Rect, scale int, col uint32, text string) {
	tw := TextWidth(scale, text)
	th := 7 * scale
	tx := r.X + (r.W-tw)/2
	ty := r.Y + (r.H-th)/2
	c.DrawText(tx, ty, scale, col, text)
}

// RenderMeshWallpaper pre-renders a rich obsidian/saffron/indigo/emerald desktop wallpaper.
func RenderMeshWallpaper(w, h, stride int) []byte {
	c := NewCanvas(w, h, stride)
	fw, fh := float64(w), float64(h)
	for y := 0; y < h; y++ {
		ny := float64(y) / fh
		row := y * stride
		for x := 0; x < w; x++ {
			nx := float64(x) / fw

			// Deep obsidian base gradient
			r := 6.0 + ny*10.0
			g := 10.0 + ny*16.0
			b := 22.0 + ny*34.0

			// Saffron warm glow (top-left)
			dx1, dy1 := (nx-0.16)*1.2, ny-0.22
			g1 := math.Exp(-(dx1*dx1 + dy1*dy1) * 5.2)
			r += g1 * 125.0
			g += g1 * 58.0
			b += g1 * 14.0

			// Indigo-cyan glow (center-right)
			dx2, dy2 := (nx-0.78)*1.1, ny-0.36
			g2 := math.Exp(-(dx2*dx2 + dy2*dy2) * 4.5)
			r += g2 * 26.0
			g += g2 * 76.0
			b += g2 * 155.0

			// Emerald glow (bottom-center)
			dx3, dy3 := (nx-0.52)*1.2, ny-0.88
			g3 := math.Exp(-(dx3*dx3 + dy3*dy3) * 6.0)
			r += g3 * 12.0
			g += g3 * 102.0
			b += g3 * 68.0

			i := row + x*4
			c.Buf[i] = clampByte(b)
			c.Buf[i+1] = clampByte(g)
			c.Buf[i+2] = clampByte(r)
			c.Buf[i+3] = 0xFF
		}
	}
	// Subtle Ashoka-inspired concentric ring emblem on wallpaper
	cx, cy := w/2, h/2-20
	c.StrokeCircle(cx, cy, 190, 2, 0xFFFFFF, 16)
	c.StrokeCircle(cx, cy, 130, 1, 0xFF9933, 22)
	return c.Buf
}

func clampByte(v float64) byte {
	if v < 0 {
		return 0
	}
	if v > 255 {
		return 255
	}
	return byte(v)
}

func minInt(a, b int) int {
	if a < b {
		return a
	}
	return b
}

func maxInt(a, b int) int {
	if a > b {
		return a
	}
	return b
}

// DrawAppIcon draws a crisp minimalist vector glyph centered in the rounded tile.
func (c *Canvas) DrawAppIcon(tile Rect, kind string) {
	cx := tile.X + tile.W/2
	cy := tile.Y + tile.H/2
	switch kind {
	case "terminal":
		// ">_"
		c.FillRoundRect(tile.X+22, tile.Y+24, tile.W-44, tile.H-48, 8, 0x050A14, 150)
		c.DrawText(tile.X+30, tile.Y+36, 3, 0x4DF5B0, ">_")
	case "files":
		c.FillRoundRect(tile.X+22, tile.Y+28, 30, 12, 5, 0xFFFFFF, 220)
		c.FillRoundRect(tile.X+22, tile.Y+36, tile.W-44, tile.H-60, 8, 0xFFFFFF, 235)
		c.FillRect(tile.X+28, tile.Y+52, tile.W-56, 4, 0x3B82F6, 160)
	case "network":
		c.StrokeCircle(cx, cy, 22, 3, 0xFFFFFF, 235)
		c.FillRect(cx-22, cy-1, 44, 3, 0xFFFFFF, 210)
		c.FillRect(cx-1, cy-22, 3, 44, 0xFFFFFF, 210)
		c.FillCircle(cx, cy, 5, 0x22D3EE, 255)
	case "security":
		c.FillRoundRect(cx-20, cy-22, 40, 32, 10, 0xFFFFFF, 235)
		c.FillRoundRect(cx-14, cy+6, 28, 16, 10, 0xFFFFFF, 235)
		c.FillCircle(cx, cy-2, 8, 0x10B981, 255)
	case "system":
		c.FillRect(cx-20, cy+6, 10, 16, 0xFFFFFF, 220)
		c.FillRect(cx-5, cy-8, 10, 30, 0xFFFFFF, 240)
		c.FillRect(cx+10, cy-20, 10, 42, 0xFFFFFF, 255)
	case "power":
		c.StrokeCircle(cx, cy+2, 18, 4, 0xFFFFFF, 240)
		c.FillRect(cx-3, cy-22, 6, 22, 0xFFFFFF, 255)
	}
}

func (c *Canvas) DrawCursor(px, py int) {
	// Crisp arrow-dot pointer
	c.FillCircle(px, py, 9, 0x050A14, 150)
	c.FillCircle(px, py, 6, 0xFFFFFF, 245)
	c.FillCircle(px, py, 3, 0xFF9933, 255)
}
