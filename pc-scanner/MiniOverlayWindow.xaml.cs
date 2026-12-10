using System;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;

namespace JSAlbionPcScanner;

public partial class MiniOverlayWindow : Window
{
    private const int GWL_EXSTYLE = -20;
    private const int WS_EX_TRANSPARENT = 0x00000020;

    [DllImport("user32.dll")]
    private static extern int GetWindowLong(IntPtr hwnd, int index);

    [DllImport("user32.dll")]
    private static extern int SetWindowLong(IntPtr hwnd, int index, int newStyle);

    private readonly PcConfig _cfg;
    private int _activeTab;

    public event Action<bool>? LockChanged;

    public MiniOverlayWindow(PcConfig cfg)
    {
        InitializeComponent();
        _cfg = cfg;
        Left = cfg.OverlayX;
        Top = cfg.OverlayY;
        Width = Math.Clamp(cfg.OverlayWidth, 240, 720);
        Height = Math.Clamp(cfg.OverlayHeight, 180, 650);
        Opacity = Math.Clamp(cfg.OverlayOpacity, 0.35, 1.0);
        ApplyLanguage();
        UpdateTabColors();
    }

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        SetClickThrough(_cfg.OverlayClickThrough);
    }

    public void ApplyLanguage()
    {
        TabInspect.Content = PcI18n.T(_cfg.Language, "tab_inspect");
        TabStats.Content = PcI18n.T(_cfg.Language, "tab_stats");
        TabDps.Content = PcI18n.T(_cfg.Language, "tab_dps");
        TabLoot.Content = PcI18n.T(_cfg.Language, "tab_loot");
    }

    public void SetClickThrough(bool clickThrough)
    {
        _cfg.OverlayClickThrough = clickThrough;
        BtnLock.Content = clickThrough ? "🔒" : "🔓";
        var hwnd = new WindowInteropHelper(this).Handle;
        if (hwnd == IntPtr.Zero) return;
        int ext = GetWindowLong(hwnd, GWL_EXSTYLE);
        if (clickThrough)
            SetWindowLong(hwnd, GWL_EXSTYLE, ext | WS_EX_TRANSPARENT);
        else
            SetWindowLong(hwnd, GWL_EXSTYLE, ext & ~WS_EX_TRANSPARENT);
    }

    private void BtnLock_Click(object sender, RoutedEventArgs e)
    {
        bool next = !_cfg.OverlayClickThrough;
        SetClickThrough(next);
        _cfg.Save();
        LockChanged?.Invoke(next);
    }

    private void Window_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (_cfg.OverlayClickThrough) return;
        if (e.ButtonState == MouseButtonState.Pressed)
        {
            try
            {
                DragMove();
                _cfg.OverlayX = Left;
                _cfg.OverlayY = Top;
                _cfg.Save();
            }
            catch { }
        }
    }

    private void Tab_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button btn && int.TryParse(btn.Tag?.ToString(), out int idx))
        {
            _activeTab = idx;
            UpdateTabColors();
        }
    }

    private void UpdateTabColors()
    {
        var activeBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#D4AF37"));
        var activeFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#090D16"));
        var normalBg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#1E293B"));
        var normalFg = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#E2E8F0"));
        Button[] tabs = { TabInspect, TabStats, TabDps, TabLoot };
        for (int i = 0; i < tabs.Length; i++)
        {
            tabs[i].Background = i == _activeTab ? activeBg : normalBg;
            tabs[i].Foreground = i == _activeTab ? activeFg : normalFg;
        }
    }

    public void RenderSnapshot(LiveSnapshotDto snap)
    {
        TxtZone.Text = string.IsNullOrWhiteSpace(snap.CurrentCity) ? "" : snap.CurrentCity;

        if (snap.QuickCheckAlert != null && !string.IsNullOrWhiteSpace(snap.QuickCheckAlert.PlayerName))
        {
            var qa = snap.QuickCheckAlert;
            AlertBanner.Visibility = Visibility.Visible;
            TxtAlert.Text = $"🚨 {qa.PlayerName} [{qa.GuildName}] · {qa.ItemPower} IP · ~{Fmt(qa.EstValue)} ({qa.ZoneName} {qa.Direction})";
        }
        else
        {
            AlertBanner.Visibility = Visibility.Collapsed;
        }

        var sb = new StringBuilder();
        if (_activeTab == 0) // Inspect
        {
            if (snap.CheckLog.Count == 0)
            {
                sb.Append(PcI18n.T(_cfg.Language, "no_inspect"));
            }
            else
            {
                foreach (var c in snap.CheckLog.Take(6))
                {
                    string guild = string.IsNullOrWhiteSpace(c.GuildName) ? "" : $" [{c.GuildName}]";
                    string eq = c.EquipmentUniqueNames.Count > 0 ? string.Join(", ", c.EquipmentUniqueNames.Take(4)) : "-";
                    sb.AppendLine($"🔍 {c.PlayerName}{guild} · {c.ItemPower} IP · ~{Fmt(c.EstimatedGearValue)}");
                    sb.AppendLine($"   {eq}");
                }
            }
        }
        else if (_activeTab == 1) // Fame + Gather + Fishing
        {
            sb.AppendLine($"⭐ Fame: {Fmt(snap.RedFame)} (Yellow: {Fmt(snap.YellowFame)}) · {Fmt(snap.FamePerHour)}/h");
            sb.AppendLine($"💰 Silver: {Fmt(snap.SilverGained)} ({Fmt(snap.SilverPerHour)}/h)");
            sb.AppendLine($"⛏️ Gather: {Fmt(snap.GatherCount)} · Fame: {Fmt(snap.GatherFame)}");
            if (snap.FishingCount > 0 || snap.FishingFame > 0)
                sb.AppendLine($"🎣 Fishing: {Fmt(snap.FishingCount)} · Fame: {Fmt(snap.FishingFame)}");
            sb.AppendLine($"💵 Gather Profit: {Fmt(snap.GatherProfit)} ({Fmt(snap.GatherProfitPerHour)}/h)");
        }
        else if (_activeTab == 2) // DPS
        {
            var list = snap.PartyDps.Count > 0 ? snap.PartyDps : snap.OtherDps;
            if (list.Count == 0)
            {
                sb.Append(PcI18n.T(_cfg.Language, "waiting_data"));
            }
            else
            {
                int i = 1;
                foreach (var m in list.Take(7))
                {
                    string heal = m.Healing > 0 ? $" | 💚{Fmt(m.Hps)}/s" : "";
                    sb.AppendLine($"{i++}. {m.Name}: {Fmt(m.Damage)} ({Fmt(m.Dps)}/s · {m.Pct}%){heal}");
                }
            }
        }
        else if (_activeTab == 3) // Loot (compact & sorted)
        {
            var allLoot = snap.SelfLoot.Concat(snap.OtherLoot)
                .GroupBy(x => string.IsNullOrWhiteSpace(x.UniqueName) ? x.ItemName : x.UniqueName)
                .Select(g => new { Name = g.First().ItemName, Qty = g.Sum(x => x.Quantity), Looter = g.First().Looter })
                .Take(8)
                .ToList();
            if (allLoot.Count == 0)
            {
                sb.Append(PcI18n.T(_cfg.Language, "waiting_data"));
            }
            else
            {
                foreach (var l in allLoot)
                    sb.AppendLine($"🎒 [{l.Looter}] {l.Name} x{l.Qty}");
            }
        }
        TxtBody.Text = sb.ToString().TrimEnd();
    }

    private static string Fmt(long n)
    {
        if (n >= 1_000_000) return $"{n / 1_000_000.0:0.##}M";
        if (n >= 1_000) return $"{n / 1_000.0:0.#}k";
        return n.ToString("N0");
    }
}
