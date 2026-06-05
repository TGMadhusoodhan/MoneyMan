import 'package:flutter/material.dart';
import 'package:hive/hive.dart';
import 'package:syncfusion_flutter_charts/charts.dart';
import 'package:moneyman/models/transaction.dart';

/// Pie chart showing monthly spending breakdown by tag
class TransactionChart extends StatelessWidget {
  final Box<Transaction> transactionBox;
  const TransactionChart(this.transactionBox, {Key? key}) : super(key: key);

  List<ChartTagData> _getTagData() {
    final now = DateTime.now();
    // filter only this month's transactions
    final monthTx = transactionBox.values.where((tx) =>
      tx.date.year == now.year && tx.date.month == now.month
    );
    // aggregate by tag
    final Map<String, double> tagTotals = {};
    for (var tx in monthTx) {
      tagTotals.update(tx.tag, (value) => value + tx.amount, ifAbsent: () => tx.amount);
    }
    // convert to list
    return tagTotals.entries.map((e) => ChartTagData(e.key, e.value)).toList();
  }

  @override
  Widget build(BuildContext context) {
    final data = _getTagData();
    return Card(
      elevation: 4,
      margin: const EdgeInsets.all(10),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: SfCircularChart(
          title: ChartTitle(text: 'This Month Spending by Tag'),
          legend: Legend(isVisible: true, overflowMode: LegendItemOverflowMode.wrap),
          tooltipBehavior: TooltipBehavior(enable: true),
          series: <PieSeries<ChartTagData, String>>[
            PieSeries<ChartTagData, String>(
              dataSource: data,
              xValueMapper: (ChartTagData d, _) => d.tag,
              yValueMapper: (ChartTagData d, _) => d.amount,
              dataLabelMapper: (ChartTagData d, _) => '${d.tag}: ₹${d.amount.toStringAsFixed(0)}',
              dataLabelSettings: DataLabelSettings(isVisible: true),
            )
          ],
        ),
      ),
    );
  }
}

/// Data model for pie chart segments
class ChartTagData {
  final String tag;
  final double amount;
  ChartTagData(this.tag, this.amount);
}
