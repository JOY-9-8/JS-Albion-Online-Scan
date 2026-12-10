using System;
using System.Windows;
using System.Windows.Threading;

namespace JSAlbionPcScanner;

public partial class MessengerToastWindow : Window
{
    private static MessengerToastWindow? _current;
    private readonly DispatcherTimer _autoCloseTimer;

    public MessengerToastWindow()
    {
        InitializeComponent();
        _autoCloseTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(5) };
        _autoCloseTimer.Tick += (_, _) =>
        {
            _autoCloseTimer.Stop();
            try { Close(); } catch { }
        };
    }

    public static void ShowToast(string senderLabel, string title, string line1, string line2)
    {
        Application.Current.Dispatcher.Invoke(() =>
        {
            try
            {
                _current?._autoCloseTimer.Stop();
                _current?.Close();
            }
            catch { }

            var toast = new MessengerToastWindow();
            toast.TxtSender.Text = senderLabel;
            toast.TxtTitle.Text = title;
            toast.TxtLine1.Text = line1;
            toast.TxtLine2.Text = line2;

            var area = SystemParameters.WorkArea;
            toast.Left = area.Right - toast.Width - 16;
            toast.Top = area.Bottom - toast.Height - 16;
            _current = toast;
            toast.Show();
            toast._autoCloseTimer.Start();
        });
    }

    private void BtnClose_Click(object sender, RoutedEventArgs e)
    {
        _autoCloseTimer.Stop();
        Close();
    }
}
