param(
    [string]$Original = "$PSScriptRoot/../docs/art/swingrdp-icon-original.png",
    [string]$Resources = "$PSScriptRoot/../app/src/main/res"
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

Add-Type -ReferencedAssemblies 'System.Drawing' -TypeDefinition @'
using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;

public static class SwingRdpIcon
{
    private static bool IsContent(Color c, Color bg)
    {
        return Math.Abs(c.R - bg.R) + Math.Abs(c.G - bg.G) + Math.Abs(c.B - bg.B) + Math.Abs(c.A - bg.A) > 40;
    }

    public static string Generate(string sourcePath, string resDir)
    {
        using (var src = new Bitmap(sourcePath))
        {
            Color bg = src.GetPixel(0, 0);
            int minX = src.Width, minY = src.Height, maxX = -1, maxY = -1;
            for (int y = 0; y < src.Height; y++)
                for (int x = 0; x < src.Width; x++)
                    if (IsContent(src.GetPixel(x, y), bg))
                    {
                        if (x < minX) minX = x;
                        if (x > maxX) maxX = x;
                        if (y < minY) minY = y;
                        if (y > maxY) maxY = y;
                    }
            if (maxX < 0) throw new InvalidOperationException("the artwork has no content");
            double cx = (minX + maxX) / 2.0;
            double cy = (minY + maxY) / 2.0;
            double maxR = 0;
            for (int y = minY; y <= maxY; y++)
                for (int x = minX; x <= maxX; x++)
                    if (IsContent(src.GetPixel(x, y), bg))
                    {
                        double dx = x - cx, dy = y - cy;
                        double r = Math.Sqrt(dx * dx + dy * dy);
                        if (r > maxR) maxR = r;
                    }
            var box = Rectangle.FromLTRB(minX, minY, maxX + 1, maxY + 1);

            int[] legacy = { 48, 72, 96, 144, 192 };
            int[] adaptive = { 108, 162, 216, 324, 432 };
            string[] dirs = { "mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi" };
            for (int i = 0; i < dirs.Length; i++)
            {
                string dir = Path.Combine(resDir, dirs[i]);
                Directory.CreateDirectory(dir);
                Save(Legacy(src, box, bg, cx, cy, maxR, legacy[i], false), Path.Combine(dir, "ic_launcher.png"));
                Save(Legacy(src, box, bg, cx, cy, maxR, legacy[i], true), Path.Combine(dir, "ic_launcher_round.png"));
                Save(Foreground(src, box, cx, cy, maxR, adaptive[i]), Path.Combine(dir, "ic_launcher_foreground.png"));
            }
            return string.Format(
                "background=#{0:X2}{1:X2}{2:X2} contentBox={3} center=({4:0.0},{5:0.0}) radius={6:0.0}",
                bg.R, bg.G, bg.B, box, cx, cy, maxR);
        }
    }

    private static Bitmap Legacy(Bitmap src, Rectangle box, Color bg, double cx, double cy, double maxR, int size, bool round)
    {
        var bmp = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (var g = Graphics.FromImage(bmp))
        {
            Prepare(g);
            if (round)
            {
                // Graphics.Clear ignores the clip, so fill the clipped ellipse instead.
                using (var path = new GraphicsPath())
                {
                    path.AddEllipse(0, 0, size, size);
                    g.SetClip(path);
                    using (var brush = new SolidBrush(bg)) g.FillPath(brush, path);
                    Draw(g, src, box, cx, cy, maxR, size);
                }
            }
            else
            {
                g.Clear(bg);
                Draw(g, src, box, cx, cy, maxR, size);
            }
        }
        return bmp;
    }

    private static Bitmap Foreground(Bitmap src, Rectangle box, double cx, double cy, double maxR, int size)
    {
        var bmp = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (var g = Graphics.FromImage(bmp))
        {
            Prepare(g);
            g.Clear(Color.Transparent);
            Draw(g, src, box, cx, cy, maxR, size);
        }
        return bmp;
    }

    private static void Prepare(Graphics g)
    {
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
        g.PixelOffsetMode = PixelOffsetMode.HighQuality;
        g.CompositingQuality = CompositingQuality.HighQuality;
    }

    // Every non-background pixel stays inside the 66dp safe circle of an adaptive icon.
    private static void Draw(Graphics g, Bitmap src, Rectangle box, double cx, double cy, double maxR, int size)
    {
        double safeRadius = size * (33.0 / 108.0) * 0.98;
        double scale = safeRadius / maxR;
        float left = (float)(size / 2.0 - (cx - box.X) * scale);
        float top = (float)(size / 2.0 - (cy - box.Y) * scale);
        var dest = new RectangleF(left, top, (float)(box.Width * scale), (float)(box.Height * scale));
        g.DrawImage(src, dest, box, GraphicsUnit.Pixel);
    }

    private static void Save(Bitmap bmp, string path)
    {
        using (bmp) bmp.Save(path, ImageFormat.Png);
    }
}
'@

$report = [SwingRdpIcon]::Generate((Resolve-Path -LiteralPath $Original).Path, (Resolve-Path -LiteralPath $Resources).Path)
Write-Output $report
