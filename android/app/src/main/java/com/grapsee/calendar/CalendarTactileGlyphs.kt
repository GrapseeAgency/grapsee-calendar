package com.grapsee.calendar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** A single optical grid and line weight for all Calendar sheet artwork. */
internal enum class TactileGlyph {
    Arrow, Add, Calendar, Layers, Clock, Search, Edit, Trash, Lock, Check, Info,
    Duration15, Duration30, Duration45, Duration60, Duration90, Duration120, Duration180, Duration240,
    CalendarAdd, FocusSet, DayStart, TimeFormat, Theme, Filter, CalendarCheck, Pin, Video,
    Offline, Backup, Restore, Download, Upload, Shield, Repeat, Week, Month, Year, Day, ThreeDay,
    Agenda, Globe, Link, Refresh, Person, Work, Leaf, Target, File, Ics, Json, Warning, Cross,
    ArrowLeft, ArrowRight, SelectionSeal,
}
internal enum class TactileCue { Arrow, Add, Check, None }

@Composable
internal fun TactileIcon(glyph:TactileGlyph,color:Color,measure:Dp=18.dp) {
    Canvas(Modifier.size(measure)) {
        val unit=size.minDimension/24f
        val line=unit*1.65f
        val style=Stroke(line,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun p(x:Number,y:Number)=Offset(x.toFloat()*unit,y.toFloat()*unit)
        fun mark(x:Number,y:Number,a:Number,b:Number,c:Color=color,w:Float=line) =
            drawLine(c,p(x,y),p(a,b),w,StrokeCap.Round)
        fun poly(vararg xy:Number,closed:Boolean=false,c:Color=color) {
            val path=Path().apply {
                moveTo(xy[0].toFloat()*unit,xy[1].toFloat()*unit)
                for(i in 2 until xy.size step 2) lineTo(xy[i].toFloat()*unit,xy[i+1].toFloat()*unit)
                if(closed) close()
            }
            drawPath(path,c,style=style)
        }
        fun round(x:Number,y:Number,w:Number,h:Number,r:Number=2,c:Color=color) =
            drawRoundRect(c,p(x,y),Size(w.toFloat()*unit,h.toFloat()*unit),CornerRadius(r.toFloat()*unit),style=style)
        fun disk(x:Number,y:Number,r:Number,c:Color=color) = drawCircle(c,r.toFloat()*unit,p(x,y))
        fun ring(x:Number,y:Number,r:Number,c:Color=color) = drawCircle(c,r.toFloat()*unit,p(x,y),style=style)
        fun arc(x:Number,y:Number,w:Number,h:Number,start:Float,sweep:Float,c:Color=color,stroke:Stroke=style) =
            drawArc(c,start,sweep,false,p(x,y),Size(w.toFloat()*unit,h.toFloat()*unit),style=stroke)
        fun miniCheck(x:Float,y:Float,c:Color=color) = poly(x-2.6f,y,x-.6f,y+2f,x+2.8f,y-2.2f,c=c)
        fun calendar(x:Float=3f,y:Float=5f,w:Float=18f,h:Float=16f) {
            round(x,y,w,h,2.5)
            mark(x,y+4.8f,x+w,y+4.8f)
            mark(x+4, y-2.3f, x+4, y+2.7f)
            mark(x+w-4, y-2.3f, x+w-4, y+2.7f)
        }
        fun cardLines(x:Int,y:Int,w:Int) {mark(x,y,x+w,y);mark(x,y+4,x+w-2,y+4)}
        fun dateGrid(cols:Int,rows:Int,x:Float,y:Float,w:Float,h:Float) {
            val stepX=w/cols;val stepY=h/rows
            for(row in 0 until rows)for(col in 0 until cols)disk(x+(col+.5f)*stepX,y+(row+.5f)*stepY,.80f)
        }
        fun clock(cx:Float=12f,cy:Float=12f,r:Float=8.3f) {
            ring(cx,cy,r);mark(cx,cy-4,cx,cy);mark(cx,cy,cx+3.1f,cy+2.1f)
        }
        fun duration(min:Int) {
            val sweep=min.coerceAtMost(60)/60f*360f
            val theta=(sweep-90f)*Math.PI/180.0
            val x=12f+cos(theta).toFloat()*4.3f
            val y=11.5f+sin(theta).toFloat()*4.3f
            arc(3.8,3.3,16.4,16.4,-90f,360f,color.copy(alpha=.29f))
            arc(3.8,3.3,16.4,16.4,-90f,sweep,color,Stroke(2.05f*unit,cap=StrokeCap.Round))
            if(min<60){mark(12,11.5,x,y);disk(12,11.5,1.1)}
            else {
                val pips=when(min){60->1;90->2;120->3;180->4;else->5}
                val start=12f-(pips-1)*1.65f
                for(i in 0 until pips) {
                    if(min==90 && i==1) mark(start+i*3.3f,11.5,start+i*3.3f+1.3f,11.5)
                    else disk(start+i*3.3f,11.5,.8)
                }
            }
        }
        when(glyph){
            TactileGlyph.Arrow,TactileGlyph.ArrowRight->poly(9,5.5,15.5,12,9,18.5)
            TactileGlyph.ArrowLeft->poly(15.5,5.5,9,12,15.5,18.5)
            TactileGlyph.Add->{mark(5,12,19,12);mark(12,5,12,19)}
            TactileGlyph.Cross->{mark(6,6,18,18);mark(18,6,6,18)}
            TactileGlyph.Check->miniCheck(12f,12f)
            TactileGlyph.SelectionSeal->{ring(12,12,8.7);miniCheck(12f,12f)}
            TactileGlyph.Calendar,TactileGlyph.Month->{calendar();dateGrid(3,2,5.5f,10.5f,13f,9f)}
            TactileGlyph.CalendarAdd,TactileGlyph.CalendarCheck->{
                calendar(3f,5f,16f,15f)
                dateGrid(2,1,5f,11.3f,7.4f,4.4f)
                ring(18.7,17.4,4.8)
                if(glyph==TactileGlyph.CalendarAdd){mark(16.8,17.4,20.7,17.4);mark(18.7,15.5,18.7,19.4)}
                else miniCheck(18.7f,17.4f)
            }
            TactileGlyph.Layers,TactileGlyph.FocusSet->{
                poly(2.7,8.2,11.8,3.6,21.1,8.2,11.8,12.9,closed=true)
                poly(2.7,12.5,11.8,17.2,16.3,14.9)
                poly(2.7,16.4,11.8,21.1,14.0,20.0)
                if(glyph==TactileGlyph.FocusSet){round(15.6,14.6,6.7,6.1,1);arc(17,11.8,4,5.1,180f,180f)}
                else poly(16.3,14.9,21.1,12.5)
            }
            TactileGlyph.Clock->clock()
            TactileGlyph.Duration15->duration(15)
            TactileGlyph.Duration30->duration(30)
            TactileGlyph.Duration45->duration(45)
            TactileGlyph.Duration60->duration(60)
            TactileGlyph.Duration90->duration(90)
            TactileGlyph.Duration120->duration(120)
            TactileGlyph.Duration180->duration(180)
            TactileGlyph.Duration240->duration(240)
            TactileGlyph.Search->{ring(10.5,10.5,5.7);mark(15,15,20.5,20.5)}
            TactileGlyph.Edit->{poly(3.6,16.7,15.9,4.4,19.7,8.2,7.5,20.4,3.2,20.8,closed=true);mark(13.3,7,17,10.7)}
            TactileGlyph.Trash->{round(5.4,7.9,13.2,12.4,1.8);mark(3.4,7.4,20.6,7.4);poly(8.4,7.2,9.5,4,14.5,4,15.5,7.2)
                mark(9.5,10.9,9.5,16.8);mark(14.5,10.9,14.5,16.8)}
            TactileGlyph.Lock->{round(5.1,10.1,13.8,10,2.1);arc(7.6,3.6,8.8,10,180f,180f);mark(12,14.4,12,16.6)}
            TactileGlyph.Info->{ring(12,12,8.4);disk(12,7.9,1);mark(12,11,12,16)}
            TactileGlyph.DayStart->{mark(3,17,21,17);arc(7,11,10,10,180f,180f);mark(12,3.5,12,7);mark(4.5,8.4,7,10.7);mark(19.5,8.4,17,10.7)}
            TactileGlyph.TimeFormat->{round(3,5.1,18,13.8,3);disk(12,10,1);disk(12,14,1);mark(6.5,10,8.4,10);mark(15.6,14,17.5,14)}
            TactileGlyph.Theme->{arc(3.5,3.4,17,17,22f,254f);arc(9.2,2.1,13.1,11.9,52f,135f);mark(18,5,18,8.4);mark(16.3,6.7,19.7,6.7)}
            TactileGlyph.Filter->{poly(3.6,5,20.4,5,14.9,12.3,14.9,18.2,9.1,20,9.1,12.3,closed=true)}
            TactileGlyph.Pin->{val path=Path().apply{moveTo(12*unit,21*unit);cubicTo(8*unit,16*unit,5.7f*unit,12.7f*unit,5.7f*unit,9*unit)
                cubicTo(5.7f*unit,1.5f*unit,18.3f*unit,1.5f*unit,18.3f*unit,9*unit);cubicTo(18.3f*unit,12.7f*unit,16*unit,16*unit,12*unit,21*unit);close()}
                drawPath(path,color,style=style);ring(12,9.1,2.2)}
            TactileGlyph.Video->{round(3,6,13,12,2.2);poly(16,10,21,7.7,21,16.3,16,14)}
            TactileGlyph.Offline->{arc(3,6,14,13,120f,220f);arc(13,10,8,8,255f,190f);mark(5,3,21,21)}
            TactileGlyph.Backup->{round(3,7,18,13,2);mark(3,11.3,21,11.3);poly(8.5,15.5,12,12.8,15.5,15.5);mark(12,13.4,12,18)}
            TactileGlyph.Restore,TactileGlyph.Refresh->{arc(5,5,14,14,-35f,282f);poly(4,6,4,11,9,11);if(glyph==TactileGlyph.Restore){mark(12,8.3,12,12);mark(12,12,14.6,13.3)}}
            TactileGlyph.Download,TactileGlyph.Upload->{
                poly(4.2,15.2,4.2,20,19.8,20,19.8,15.2)
                val up=glyph==TactileGlyph.Upload
                mark(12,4,12,15)
                if(up)poly(8.5,7.2,12,4,15.5,7.2)else poly(8.5,11.8,12,15,15.5,11.8)
            }
            TactileGlyph.Shield->{poly(12,3,20,6.1,19,14.4,16.3,18.3,12,21,7.7,18.3,5,14.4,4,6.1,closed=true)
                miniCheck(12f,11.4f)}
            TactileGlyph.Repeat->{poly(4,8,18.5,8,18.5,12);poly(15.2,5,18.5,8,15.2,11);poly(20,16,5.5,16,5.5,12);poly(8.8,13,5.5,16,8.8,19)}
            TactileGlyph.Week->{calendar();for (x in 0..6) disk(5.9+x*2.0,14.9,.77)}
            TactileGlyph.Year->{round(3,4,18,16,2.5);for(y in 0..2)for(x in 0..3)round(5.3+x*3.5,6.5+y*4,2.1,1.6,.45)}
            TactileGlyph.Day->{calendar();round(8.3,12.2,7.5,5.4,1.0)}
            TactileGlyph.ThreeDay->{calendar();for(x in 0..2)mark(7.9+x*4.1,12.5,7.9+x*4.1,17.6)}
            TactileGlyph.Agenda->{for(y in 0..2){disk(4.8,6.5+y*5.4,1.05);mark(9,6.5+y*5.4,19,6.5+y*5.4)}}
            TactileGlyph.Globe->{ring(12,12,8.4);arc(7.6,3.7,8.8,16.6,0f,360f);mark(4,12,20,12)}
            TactileGlyph.Link->{arc(3.5,8,10,9,40f,280f);arc(10.5,7,10,9,220f,280f);mark(9,13.8,15,10.2)}
            TactileGlyph.Person->{ring(12,8,3.6);arc(4.3,12.1,15.4,13,180f,180f)}
            TactileGlyph.Work->{round(3.5,7.7,17,12.2,2);poly(8.9,7.7,8.9,4,15.1,4,15.1,7.7);mark(3.6,12,20.4,12)}
            TactileGlyph.Leaf->{val path=Path().apply{moveTo(4*unit,19*unit);quadraticBezierTo(4*unit,7*unit,20*unit,4*unit)
                quadraticBezierTo(20*unit,19*unit,4*unit,19*unit);close()};drawPath(path,color,style=style);mark(5,19,15,9)}
            TactileGlyph.Target->{ring(12,12,8.4);ring(12,12,4.9);disk(12,12,1.2)}
            TactileGlyph.File,TactileGlyph.Ics,TactileGlyph.Json->{
                poly(5.1,3.3,14.3,3.3,19,8.1,19,20.6,5.1,20.6,closed=true);poly(14.3,3.7,14.3,8.1,18.5,8.1)
                if(glyph==TactileGlyph.Json){poly(10,11,8.3,12.5,9,14.1,8.3,15.8,10,17);poly(14,11,15.7,12.5,15,14.1,15.7,15.8,14,17)}
                else if(glyph==TactileGlyph.Ics){round(8.1,11.8,7.8,5.3,1);mark(8.3,13.8,15.7,13.8)}
                else cardLines(8,12,8)
            }
            TactileGlyph.Warning->{poly(12,3.6,21,19.1,3,19.1,closed=true);mark(12,8.6,12,13);disk(12,16,1)}
        }
    }
}
