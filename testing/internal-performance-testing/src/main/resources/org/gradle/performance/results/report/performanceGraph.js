(() => {
    const width = 1000;
    const height = 280;
    const margin = {top: 10, right: 20, bottom: 30, left: 60};
    const innerWidth = width - margin.left - margin.right;
    const innerHeight = height - margin.top - margin.bottom;
    const hoverRadius = 10;
    const pointRadius = 5;
    let clipPathCount = 0;

    const tooltip = () => {
        const existing = d3.select('#tooltip');
        return existing.empty() ? d3.select('body').append('div').attr('id', 'tooltip') : existing;
    };

    const highlightRow = row => {
        d3.selectAll('table.history tr').classed('highlighted', false);
        d3.select(row).classed('highlighted', true);
    };

    const shortCommitIds = commits => commits.map(commit => commit.substring(0, 7)).join('|');

    function tooltipText(point, label, unit, executionLabels) {
        if (!executionLabels) {
            return `${point.y} ${unit}`;
        }
        const execution = executionLabels[point.x];
        const revision = point.series.label === execution.branch
            ? `rev: ${shortCommitIds(execution.commits)}/${execution.branch}`
            : `Version: ${point.series.label}`;
        return `${revision}, date: ${execution.date}, ${label}: ${point.y}${unit}`;
    }

    function renderGraph({chartId, series, label, unit, background = [], executionLabels}) {
        const container = d3.select(`#${chartId}`);
        container.selectAll('*').remove();
        if (!series || !series.some(s => s.data.length)) {
            container.append('p').text('No data');
            return;
        }
        const minY = unit === '%' ? -100 : 0;
        const points = series.flatMap(s => s.data.map(([x, y]) => ({series: s, x, y})));
        const hidden = new Set();
        const color = d3.scaleOrdinal(series.map(s => s.label), d3.schemeTableau10);

        const [minX, maxX] = d3.extent(points, p => p.x);
        const initialX = [minX - 0.5, maxX + 0.5];
        const initialY = [Math.min(minY, d3.min(points, p => p.y)), d3.max(points, p => p.y)];
        const x = d3.scaleLinear().domain(initialX).range([0, innerWidth]);
        const y = d3.scaleLinear().domain(initialY).nice().range([innerHeight, 0]);

        const svg = container.append('svg')
            .attr('viewBox', `0 0 ${width} ${height}`)
            .attr('role', 'img')
            .attr('aria-label', label);
        const clipId = `chart-clip-${++clipPathCount}`;
        svg.append('clipPath').attr('id', clipId)
            .append('rect')
            .attr('x', -pointRadius).attr('y', -pointRadius)
            .attr('width', innerWidth + 2 * pointRadius).attr('height', innerHeight + 2 * pointRadius);

        const plot = svg.append('g').attr('transform', `translate(${margin.left},${margin.top})`);
        const xAxis = plot.append('g').attr('class', 'axis').attr('transform', `translate(0,${innerHeight})`);
        const yAxis = plot.append('g').attr('class', 'axis');
        const content = plot.append('g').attr('clip-path', `url(#${clipId})`);
        const bands = content.append('g');
        const lines = content.append('g');
        const marks = content.append('g');
        const hoverMarker = content.append('circle').attr('class', 'hover-marker').attr('r', pointRadius).style('display', 'none');
        const line = d3.line().x(d => x(d[0])).y(d => y(d[1]));
        const executionDate = i => executionLabels[i] ? executionLabels[i].date : '';

        function draw(duration = 0) {
            const t = svg.transition().duration(duration);
            const xTicks = x.ticks(innerWidth / 100).filter(Number.isInteger);
            xAxis.transition(t).call(d3.axisBottom(x).tickValues(xTicks).tickFormat(executionLabels ? executionDate : d3.format('d')));
            yAxis.transition(t).call(d3.axisLeft(y).tickSize(-innerWidth));

            bands.selectAll('rect')
                .data(background)
                .join('rect')
                .attr('fill', d => d.color)
                .attr('y', 0)
                .attr('height', innerHeight)
                .transition(t)
                .attr('x', d => x(d.xaxis.from))
                .attr('width', d => x(d.xaxis.to) - x(d.xaxis.from));

            const visible = series.filter(s => !hidden.has(s.label));
            lines.selectAll('path')
                .data(visible, s => s.label)
                .join('path')
                .attr('class', 'series-line')
                .attr('stroke', s => color(s.label))
                .transition(t)
                .attr('d', s => line(s.data));
            marks.selectAll('circle')
                .data(points.filter(p => !hidden.has(p.series.label)), p => `${p.series.label}:${p.x}`)
                .join('circle')
                .attr('class', 'series-point')
                .attr('r', 3)
                .attr('stroke', p => color(p.series.label))
                .transition(t)
                .attr('cx', p => x(p.x))
                .attr('cy', p => y(p.y));
        }

        function nearestPoint(event) {
            const [mx, my] = d3.pointer(event, plot.node());
            const candidates = points.filter(p => !hidden.has(p.series.label));
            const nearest = d3.least(candidates, p => Math.hypot(x(p.x) - mx, y(p.y) - my));
            return nearest && Math.hypot(x(nearest.x) - mx, y(nearest.y) - my) <= hoverRadius ? nearest : undefined;
        }

        function hideTooltip() {
            hoverMarker.style('display', 'none');
            tooltip().style('display', 'none');
        }

        function zoomed({selection}) {
            if (!selection) {
                return;
            }
            const [[x0, y0], [x1, y1]] = selection;
            x.domain([x.invert(x0), x.invert(x1)]);
            y.domain([y.invert(y1), y.invert(y0)]);
            brushLayer.call(brush.move, null);
            hideTooltip();
            draw(500);
        }

        const brush = d3.brush()
            .extent([[0, 0], [innerWidth, innerHeight]])
            .on('end', zoomed);
        const brushLayer = plot.append('g')
            .call(brush)
            .on('dblclick', () => {
                x.domain(initialX);
                y.domain(initialY).nice();
                hideTooltip();
                draw(500);
            })
            .on('pointermove', event => {
                const point = nearestPoint(event);
                if (!point) {
                    hideTooltip();
                    return;
                }
                hoverMarker.style('display', null)
                    .attr('cx', x(point.x))
                    .attr('cy', y(point.y))
                    .attr('stroke', color(point.series.label));
                tooltip().style('display', 'block')
                    .style('left', `${event.pageX + 10}px`)
                    .style('top', `${event.pageY - 25}px`)
                    .text(tooltipText(point, label, unit, executionLabels));
            })
            .on('pointerleave', hideTooltip)
            .on('click', event => {
                const point = nearestPoint(event);
                if (!point || !executionLabels) {
                    return;
                }
                const rowId = `result${executionLabels[point.x].id}`;
                const row = document.getElementById(rowId);
                if (row) {
                    highlightRow(row);
                    history.replaceState(null, '', `#${rowId}`);
                    row.scrollIntoView({behavior: 'smooth'});
                }
            });

        d3.select(`#${chartId}Legend`)
            .attr('class', 'chart-legend-container')
            .selectAll('button')
            .data(series)
            .join('button')
            .attr('type', 'button')
            .attr('class', 'chart-legend')
            .on('click', (event, s) => {
                if (!hidden.delete(s.label)) {
                    hidden.add(s.label);
                }
                d3.select(event.currentTarget).classed('hidden-series', hidden.has(s.label));
                draw();
            })
            .call(button => button.append('span').attr('class', 'legend-swatch').style('background-color', s => color(s.label)))
            .call(button => button.append('span').text(s => s.label));

        draw();
    }

    function createPerformanceGraph(jsonFile, charts) {
        d3.json(jsonFile).then(allData => charts.forEach(chart => renderGraph({
            chartId: chart.chartId,
            series: allData[chart.field],
            label: chart.label,
            unit: chart.unit,
            background: (chart.renderBackground && allData.background) || [],
            executionLabels: allData.executionLabels
        })));
    }

    window.performanceTests = {createPerformanceGraph, renderGraph};

    document.addEventListener('DOMContentLoaded', () => {
        const row = window.location.hash && document.getElementById(decodeURIComponent(window.location.hash.substring(1)));
        if (row) {
            highlightRow(row);
        }
    });
})();
