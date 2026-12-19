using System.ComponentModel;
using NosWebcamManager.ViewModels;
using Wpf.Ui.Controls;

namespace NosWebcamManager.Views;

public partial class MainWindow : FluentWindow
{
    private readonly MainViewModel _vm = new();

    public MainWindow()
    {
        InitializeComponent();
        DataContext = _vm;
    }

    protected override void OnClosing(CancelEventArgs e)
    {
        _vm.Dispose();
        base.OnClosing(e);
    }
}
