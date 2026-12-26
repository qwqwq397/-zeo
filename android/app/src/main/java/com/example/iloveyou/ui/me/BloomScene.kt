package com.example.iloveyou.ui.me

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import com.example.iloveyou.ui.theme.*
import kotlin.random.Random

// Draw at a fixed logical width. Restrict scaling of flowers so they stay round on tall screens.
@Composable
internal fun BloomScene(modifier:Modifier, night:Boolean) {
    Canvas(modifier) {
        val u=size.width/400f
        val h=size.height/u
        val mountains=if(night)Color(0xFF8AC1B3) else Color(0xFF46786F)
        val bark=if(night)Color(0xFF937675) else Color(0xFF643F3B)
        val rose=Color(0xFFCC4A61)
        drawRect(Brush.verticalGradient(if(night) listOf(Color(0xFF263747),Color(0xFF436565),Color(0xFFA9BBAA),Paper)
            else listOf(Color(0xFFFFE4CD),Color(0xFFFFF3E2),Color(0xFFEBECDF),Paper)))
        scale(u,u,pivot=Offset.Zero) {
            val sun=Offset(201f,h*.32f)
            val sunColor=if(night)Color(0xFFFFEAAD) else Color(0xFFF1AB8A)
            drawCircle(Brush.radialGradient(listOf(sunColor.copy(.6f),sunColor.copy(0f)),sun,78f),78f,sun)
            drawCircle(sunColor,29f,sun)
            if(night)repeat(36){i->drawCircle(Color.White.copy(.6f),.5f+(i%4)*.18f,Offset(i*83%400f,i*47%(.42f*h)))}
            fun bird(x:Float,y:Float,k:Float) {
                drawPath(Path().apply {
                    moveTo(x-9*k,y-4*k);quadraticTo(x-1*k,y-3*k,x,y)
                    quadraticTo(x+3*k,y-7*k,x+13*k,y-9*k)
                    quadraticTo(x+3*k,y-4*k,x,y+2*k);close()
                },bark.copy(.78f))
            }
            bird(172f,sun.y+28,1.15f);bird(237f,sun.y-19,.85f)
            repeat(3) { i->
                val rnd=Random(9+i)
                val top=h*(.44f+.12f*i)
                val ridge=Path().apply {
                    moveTo(0f,h)
                    for(j in 0..24){
                        val x=j*18f
                        val y=top+(rnd.nextFloat()-.5f)*.13f*h
                        if(j==0)lineTo(x,y) else quadraticTo(x-9,y-5,x,y+3)
                    }
                    lineTo(424f,h);close()
                }
                drawPath(ridge,Brush.verticalGradient(listOf(mountains.copy(.2f+i*.11f),mountains.copy(.03f)),top,h*.94f))
            }
            drawPath(Path().apply{
                moveTo(0f,h*.81f);cubicTo(96f,h*.75f,159f,h*.92f,256f,h*.85f)
                quadraticTo(355f,h*.78f,400f,h*.8f);lineTo(400f,h);lineTo(0f,h);close()
            },Brush.verticalGradient(listOf(Paper.copy(.89f),Paper),h*.81f,h))
            fun plum(cx:Float,cy:Float,r:Float,c:Color){
                val p=Offset(cx,cy)
                repeat(5){a-> rotate(a*72f+cx,p){
                    drawCircle(c, r*.49f,Offset(cx,cy-r*.55f))
                    drawCircle(Color.White.copy(.14f),r*.31f,Offset(cx-.08f*r,cy-.65f*r))
                }}
                repeat(6){a->rotate(a*60f,p){
                    drawLine(Color(0xFFFFE5AA),p,Offset(cx,cy-.51f*r),r*.07f)
                    drawCircle(Color(0xFFFFD675),r*.09f,Offset(cx,cy-.51f*r))
                }}
                drawCircle(Color(0xFFFFD180),r*.16f,p)
            }
            fun branch() {
                drawPath(Path().apply{
                    moveTo(-4f,92f);lineTo(24f,59f);lineTo(57f,46f);lineTo(103f,34f)
                    lineTo(143f,14f);lineTo(185f,9f);lineTo(144f,18f);lineTo(106f,39f)
                    lineTo(58f,52f);lineTo(28f,68f);lineTo(-4f,112f);close()
                },bark)
                listOf(
                    listOf(27f,65f,35f,26f,57f,-3f),listOf(34f,41f,14f,20f,7f,20f),
                    listOf(56f,48f,92f,62f,120f,58f),listOf(98f,37f,80f,17f,83f,-3f),
                    listOf(134f,20f,156f,31f,177f,29f),listOf(105f,37f,127f,4f,123f,-5f),
                    listOf(8f,89f,36f,84f,53f,70f)
                ).forEach{ q->drawPath(Path().apply{moveTo(q[0],q[1]);lineTo(q[2],q[3]);lineTo(q[4],q[5])},
                    bark,style=Stroke(width=2.1f,cap=StrokeCap.Round)) }
                val spots=listOf(12f to 81f,31f to 57f,31f to 33f,48f to 11f,54f to 48f,
                    79f to 42f,88f to 22f,99f to 34f,124f to 13f,150f to 16f,110f to 60f,43f to 75f,160f to 29f)
                spots.forEachIndexed {i,(x,y)->
                    plum(x,y,listOf(9f,12f,7.5f,10f,8f)[i%5],listOf(rose,Color(0xFFF6A4A4),Color(0xFFA5334C),Color(0xFFED7D86))[i%4])
                }
                listOf(7f to 19f,120f to 58f,177f to 29f,184f to 9f,54f to 70f).forEach {
                    drawCircle(rose,3.6f,Offset(it.first,it.second))
                }
            }
            branch()
            withTransform({ translate(400f,4f);scale(-.89f,1.04f,Offset.Zero) }) { branch() }
            val rnd=Random(151)
            repeat(24) { i->
                val p=Offset(rnd.nextFloat()*400,h*(.16f+.81f*rnd.nextFloat()))
                rotate(rnd.nextFloat()*170,p) {
                    drawOval(rose.copy(if(i%3==0).7f else .35f),p, Size(5.5f+i%5,2.8f+i%3))
                }
            }
        }
    }
}
